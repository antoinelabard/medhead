package com.medhead.registry.adapters.out.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.stream.IntStream;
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
 * Relais de l'outbox contre un PostgreSQL réel et un Kafka simulé : lot envoyé sans attente unitaire, ordre de
 * séquence, préfixe accusé seul marqué (échec ou délai dépassé), reprise au cycle suivant, lots pleins enchaînés,
 * un seul relais actif.
 */
@ExtendWith(OutputCaptureExtension.class)
class OutboxRelayTest {

    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18.7-alpine");
    private static final String PAYLOAD_MARKER = "secret-payload-marker";

    private static DriverManagerDataSource dataSource;

    private final List<String> sent = Collections.synchronizedList(new ArrayList<>());
    private JdbcClient jdbc;
    private TransactionTemplate transactions;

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
        transactions = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        jdbc.sql("TRUNCATE outbox RESTART IDENTITY").update();
    }

    private void rows(String... keys) {
        for (String key : keys) {
            jdbc.sql("""
                            INSERT INTO outbox (event_id, topic, message_key, payload)
                            VALUES (:id, 't', :key, CAST(:payload AS jsonb))""")
                    .param("id", UUID.randomUUID()).param("key", key)
                    .param("payload", "{\"marker\":\"" + PAYLOAD_MARKER + "\"}").update();
        }
    }

    private static CompletableFuture<SendResult<String, String>> acknowledged() {
        return CompletableFuture.completedFuture(null);
    }

    /** Relais dont chaque envoi est enregistré, puis répondu par {@code answer} selon la clé. */
    @SuppressWarnings("unchecked")
    private OutboxRelay relay(int batchSize, Duration sendTimeout,
                              Function<String, CompletableFuture<SendResult<String, String>>> answer) {
        KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
        when(kafka.send(any(ProducerRecord.class))).thenAnswer(invocation -> {
            ProducerRecord<String, String> record = invocation.getArgument(0);
            sent.add(record.key());
            return answer.apply(record.key());
        });
        return new OutboxRelay(jdbc, transactions, kafka, new OutboxRelayProperties(batchSize, sendTimeout));
    }

    private OutboxRelay relay(Set<String> failing) {
        return relay(100, Duration.ofSeconds(1), key -> failing.contains(key)
                ? CompletableFuture.failedFuture(new IllegalStateException("broker down"))
                : acknowledged());
    }

    private List<String> unpublished() {
        return jdbc.sql("SELECT message_key FROM outbox WHERE published_at IS NULL ORDER BY sequence")
                .query(String.class).list();
    }

    @Test
    void aBatchOfSeveralHospitalsIsPublishedInSequenceOrderAndMarkedAfterItsAcknowledgements() {
        List<String> keys = IntStream.range(0, 1000).mapToObj(i -> "hospital-" + (i % 7) + "-" + i).toList();
        rows(keys.toArray(String[]::new));

        relay(1000, Duration.ofSeconds(1), key -> acknowledged()).relay();

        assertThat(sent).containsExactlyElementsOf(keys);
        assertThat(unpublished()).isEmpty();
    }

    @Test
    void theBatchIsSentWithoutWaitingForEachAcknowledgement() {
        rows("a", "b", "c");
        // Aucun accusé n'arrive avant l'envoi de la dernière ligne du lot : une attente ligne par ligne échouerait.
        List<CompletableFuture<SendResult<String, String>>> pending = new ArrayList<>();
        relay(100, Duration.ofSeconds(1), key -> {
            CompletableFuture<SendResult<String, String>> future = new CompletableFuture<>();
            pending.add(future);
            if (key.equals("c")) {
                pending.forEach(f -> f.complete(null));
            }
            return future;
        }).relay();

        assertThat(sent).containsExactly("a", "b", "c");
        assertThat(unpublished()).isEmpty();
    }

    @Test
    void onAFailureInTheMiddleOnlyTheAcknowledgedPrefixIsMarkedAndTheRestIsResentInOrder(CapturedOutput output) {
        rows("a", "b", "c", "d", "e");

        relay(Set.of("c")).relay();

        assertThat(sent).containsExactly("a", "b", "c", "d", "e");
        assertThat(unpublished()).as("d and e acknowledged but after the failed row").containsExactly("c", "d", "e");
        assertThat(output).contains("WARN").contains("Outbox row 3 not acknowledged").doesNotContain(PAYLOAD_MARKER);

        sent.clear();
        relay(Set.of()).relay();

        assertThat(sent).containsExactly("c", "d", "e");
        assertThat(unpublished()).isEmpty();
    }

    @Test
    void aSendRefusedByTheProducerStopsTheBatch() {
        rows("a", "b", "c");

        relay(100, Duration.ofSeconds(1), key -> {
            if (key.equals("b")) {
                throw new IllegalStateException("metadata not available");
            }
            return acknowledged();
        }).relay();

        assertThat(sent).containsExactly("a", "b");
        assertThat(unpublished()).containsExactly("b", "c");
    }

    @Test
    void noRowWithoutAcknowledgementIsMarkedWhenTheTimeoutExpires() {
        rows("a", "b", "c");
        Duration timeout = Duration.ofMillis(500);

        long start = System.nanoTime();
        relay(100, timeout, key -> key.equals("a") ? acknowledged() : new CompletableFuture<>()).relay();
        Duration elapsed = Duration.ofNanos(System.nanoTime() - start);

        assertThat(unpublished()).containsExactly("b", "c");
        assertThat(elapsed).as("one wait for the whole batch, not one per row").isLessThan(Duration.ofMillis(1000));

        sent.clear();
        relay(Set.of()).relay();

        assertThat(sent).containsExactly("b", "c");
        assertThat(unpublished()).isEmpty();
    }

    @Test
    void fullBatchesAreChainedWithoutWaitingForTheNextCycle() {
        List<String> keys = IntStream.range(0, 25).mapToObj(i -> "k" + i).toList();
        rows(keys.toArray(String[]::new));

        // Un seul cycle : cinq lots pleins, puis un lot vide qui arrête l'enchaînement.
        relay(5, Duration.ofSeconds(1), key -> acknowledged()).relay();

        assertThat(sent).containsExactlyElementsOf(keys);
        assertThat(unpublished()).isEmpty();
    }

    @Test
    void aPartialBatchEndsTheCycle() {
        rows("a", "b", "c");
        // Une ligne arrive pendant le cycle, à l'envoi de la dernière du lot partiel : elle attend le cycle suivant.
        OutboxRelay relay = relay(5, Duration.ofSeconds(1), key -> {
            if (key.equals("c")) {
                rows("d");
            }
            return acknowledged();
        });

        relay.relay();

        assertThat(sent).as("d not sent in this cycle").containsExactly("a", "b", "c");
        assertThat(unpublished()).containsExactly("d");
    }

    @Test
    void onlyOneRelayIsActiveAtATime() {
        rows("a", "b", "c");
        transactions.executeWithoutResult(status -> {
            jdbc.sql("SELECT pg_advisory_xact_lock(:key)").param("key", OutboxRelay.RELAY_LOCK_KEY)
                    .query(Object.class).single();
            // Une autre connexion tente un cycle pendant que ce verrou est détenu.
            Thread other = Thread.ofVirtual().start(() -> relay(Set.of()).relay());
            try {
                other.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });

        assertThat(sent).isEmpty();
        assertThat(unpublished()).containsExactly("a", "b", "c");
    }

    @Test
    void anOutOfRangeBatchSizeOrANonPositiveTimeoutIsRejected() {
        assertThatThrownBy(() -> new OutboxRelayProperties(0, Duration.ofSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("batch-size");
        assertThatThrownBy(() -> new OutboxRelayProperties(OutboxRelayProperties.MAX_BATCH_SIZE + 1,
                Duration.ofSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("batch-size");
        assertThatThrownBy(() -> new OutboxRelayProperties(100, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("send-timeout");
    }
}
