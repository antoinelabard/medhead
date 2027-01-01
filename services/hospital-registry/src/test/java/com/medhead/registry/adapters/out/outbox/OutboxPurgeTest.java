package com.medhead.registry.adapters.out.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Purge de l'outbox contre un PostgreSQL réel : seules les lignes relayées depuis plus longtemps que la rétention
 * disparaissent, par lots, et une base indisponible n'arrête pas le service.
 */
@ExtendWith(OutputCaptureExtension.class)
class OutboxPurgeTest {

    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18.7-alpine");
    private static final Duration RETENTION = Duration.ofHours(1);

    private static DriverManagerDataSource dataSource;

    private JdbcClient jdbc;

    @BeforeAll
    static void startDatabase() {
        POSTGRES.start();
        dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).load().migrate();
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    @BeforeEach
    void emptyOutbox() {
        jdbc = JdbcClient.create(dataSource);
        jdbc.sql("TRUNCATE outbox RESTART IDENTITY").update();
    }

    private OutboxPurge purge(int batchSize) {
        return new OutboxPurge(jdbc, new OutboxPurgeProperties(RETENTION, Duration.ofMinutes(1),
                Duration.ofMinutes(1), batchSize));
    }

    /** Insère une ligne créée il y a deux jours ; {@code publishedAgo} nul : jamais relayée. */
    private void row(String key, String publishedAgo) {
        jdbc.sql("""
                        INSERT INTO outbox (event_id, topic, message_key, payload, created_at, published_at)
                        VALUES (:id, 't', :key, '{}'::jsonb, now() - interval '2 days',
                                now() - CAST(:ago AS interval))""")
                .param("id", UUID.randomUUID()).param("key", key).param("ago", publishedAgo).update();
    }

    private List<String> remaining() {
        return jdbc.sql("SELECT message_key FROM outbox ORDER BY sequence").query(String.class).list();
    }

    @Test
    void onlyRowsPublishedLongerAgoThanTheRetentionAreDeleted() {
        row("expired", "2 hours");
        row("recent", "10 minutes");
        row("unpublished", null);
        row("expired-too", "61 minutes");

        purge(10_000).purgePass();

        assertThat(remaining()).containsExactly("recent", "unpublished");
    }

    @Test
    void anUnpublishedRowIsNeverDeletedWhateverItsAge() {
        jdbc.sql("""
                        INSERT INTO outbox (event_id, topic, message_key, payload, created_at)
                        VALUES (:id, 't', 'ancient', '{}'::jsonb, now() - interval '365 days')""")
                .param("id", UUID.randomUUID()).update();

        purge(10_000).purgePass();

        assertThat(remaining()).containsExactly("ancient");
    }

    @Test
    void aBacklogLargerThanABatchIsDeletedInSeveralBatchesInTheSamePass() {
        for (int i = 0; i < 7; i++) {
            row("expired-" + i, "2 hours");
        }
        row("unpublished", null);
        row("recent", "1 minute");

        // Un lot ne dépasse jamais sa taille, les plus anciennement relayés d'abord (ici, les premiers en séquence).
        OutboxPurge purge = purge(3);
        assertThat(purge.purgeBatch()).isEqualTo(3);
        assertThat(remaining()).startsWith("expired-3");

        jdbc.sql("TRUNCATE outbox RESTART IDENTITY").update();
        for (int i = 0; i < 7; i++) {
            row("expired-" + i, "2 hours");
        }
        row("unpublished", null);
        row("recent", "1 minute");

        purge.purgePass();

        assertThat(remaining()).containsExactly("unpublished", "recent");
    }

    @Test
    @SuppressWarnings("unchecked")
    void aRowPublishedByTheRelayIsDeletedOnceItHasAged() {
        row("pending", null);
        KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
        when(kafka.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));
        new OutboxRelay(jdbc, new TransactionTemplate(new DataSourceTransactionManager(dataSource)), kafka,
                new OutboxRelayProperties(100, Duration.ofSeconds(1))).relay();

        purge(10_000).purgePass();
        assertThat(remaining()).as("just published, kept").containsExactly("pending");

        jdbc.sql("UPDATE outbox SET published_at = published_at - interval '2 hours'").update();
        purge(10_000).purgePass();

        assertThat(remaining()).isEmpty();
    }

    @Test
    void anUnavailableDatabaseIsReportedWithoutStoppingTheService(CapturedOutput output) {
        row("expired", "2 hours");
        DriverManagerDataSource unreachable = new DriverManagerDataSource(
                "jdbc:postgresql://127.0.0.1:1/medhead?connectTimeout=1", "medhead", "medhead");
        OutboxPurge purge = new OutboxPurge(JdbcClient.create(unreachable),
                new OutboxPurgeProperties(RETENTION, Duration.ofMinutes(1), Duration.ofMinutes(1), 10_000));

        assertThatCode(purge::purgePass).doesNotThrowAnyException();
        assertThat(output).contains("WARN").contains("Outbox purge failed");

        assertThat(remaining()).containsExactly("expired");
        purge(10_000).purgePass();
        assertThat(remaining()).isEmpty();
    }

    @Test
    void theScheduledCycleHandsThePassOffAndSkipsWhileThePreviousOneRuns() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger passes = new AtomicInteger();
        OutboxPurge purge = new OutboxPurge(jdbc, new OutboxPurgeProperties(RETENTION, Duration.ofMinutes(1),
                Duration.ofMinutes(1), 10_000)) {
            @Override
            int purgeBatch() {
                passes.incrementAndGet();
                started.countDown();
                try {
                    release.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return 0;
            }
        };
        try {
            // Le cycle planifié rend la main alors que le passage est bloqué sur son propre fil.
            purge.purge();
            assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();

            purge.purge();
            assertThat(passes).as("no concurrent second pass").hasValue(1);

            release.countDown();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (passes.get() < 2 && System.nanoTime() < deadline) {
                purge.purge();
                Thread.sleep(10);
            }
            assertThat(passes).as("next cycle runs once the previous pass is over").hasValue(2);
        } finally {
            release.countDown();
            purge.destroy();
        }
    }

    @Test
    void onALargeOutboxABatchIsSelectedThroughThePartialIndexAndNoUnpublishedRowIsPurged() {
        // 300 000 lignes : 10 000 relayées et expirées, 240 000 relayées récemment, 50 000 non relayées dont
        // 1 000 très anciennes au milieu des expirées.
        jdbc.sql("""
                        INSERT INTO outbox (event_id, topic, message_key, payload, created_at, published_at)
                        SELECT gen_random_uuid(), 't', CASE WHEN g <= 11000 AND g % 11 = 0 THEN 'ancient' ELSE 'k' END,
                               '{}'::jsonb, now() - interval '2 days',
                               CASE WHEN g <= 11000 AND g % 11 = 0 THEN NULL
                                    WHEN g <= 11000 THEN now() - interval '2 hours'
                                    WHEN g <= 251000 THEN now() - interval '10 minutes' END
                        FROM generate_series(1, 300000) g""").update();
        jdbc.sql("ANALYZE outbox").update();

        String plan = String.join("\n", jdbc.sql("EXPLAIN " + OutboxPurge.SELECT_BATCH)
                .param("retentionSeconds", RETENTION.toSeconds()).param("batch", 10_000)
                .query(String.class).list());
        assertThat(plan).contains("outbox_published").doesNotContain("Seq Scan");

        purge(10_000).purgePass();

        assertThat(jdbc.sql("SELECT count(*) FROM outbox WHERE published_at IS NULL").query(Long.class).single())
                .isEqualTo(50_000L);
        assertThat(jdbc.sql("SELECT count(*) FROM outbox WHERE message_key = 'ancient'").query(Long.class).single())
                .isEqualTo(1_000L);
        assertThat(jdbc.sql("SELECT count(*) FROM outbox").query(Long.class).single()).isEqualTo(290_000L);
    }

    @Test
    void aNonPositiveBatchSizeIsRejected() {
        assertThatThrownBy(() -> new OutboxPurgeProperties(RETENTION, Duration.ofMinutes(1), Duration.ofMinutes(1), 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("batch-size");
    }
}
