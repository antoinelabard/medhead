package com.medhead.registry.adapters.out.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Relais de l'outbox contre un PostgreSQL réel et un Kafka simulé : ordre de séquence, arrêt au premier échec,
 * reprise au cycle suivant, un seul relais actif.
 */
class OutboxRelayTest {

    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18.7-alpine");

    private static DriverManagerDataSource dataSource;

    private final List<String> sent = new ArrayList<>();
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
        for (String key : List.of("a", "b", "c")) {
            jdbc.sql("INSERT INTO outbox (event_id, topic, message_key, payload) VALUES (:id, 't', :key, '{}'::jsonb)")
                    .param("id", UUID.randomUUID()).param("key", key).update();
        }
    }

    @SuppressWarnings("unchecked")
    private OutboxRelay relay(boolean failOnB) {
        KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
        when(kafka.send(any(ProducerRecord.class))).thenAnswer(invocation -> {
            ProducerRecord<String, String> record = invocation.getArgument(0);
            if (failOnB && record.key().equals("b")) {
                return CompletableFuture.failedFuture(new IllegalStateException("broker down"));
            }
            sent.add(record.key());
            return CompletableFuture.completedFuture(mock(SendResult.class));
        });
        return new OutboxRelay(jdbc, transactions, kafka,
                new OutboxRelayProperties(100, Duration.ofSeconds(1)));
    }

    private List<String> unpublished() {
        return jdbc.sql("SELECT message_key FROM outbox WHERE published_at IS NULL ORDER BY sequence")
                .query(String.class).list();
    }

    @Test
    void publishesInSequenceOrder() {
        relay(false).relay();

        assertThat(sent).containsExactly("a", "b", "c");
        assertThat(unpublished()).isEmpty();
    }

    @Test
    void stopsAtTheFirstFailureAndResumesInOrderOnTheNextCycle() {
        relay(true).relay();

        assertThat(sent).containsExactly("a");
        assertThat(unpublished()).containsExactly("b", "c");

        relay(false).relay();

        assertThat(sent).containsExactly("a", "b", "c");
        assertThat(unpublished()).isEmpty();
    }

    @Test
    void onlyOneRelayIsActiveAtATime() {
        transactions.executeWithoutResult(status -> {
            jdbc.sql("SELECT pg_advisory_xact_lock(:key)").param("key", OutboxRelay.RELAY_LOCK_KEY)
                    .query(Object.class).single();
            // Une autre connexion tente un cycle pendant que ce verrou est détenu.
            Thread other = Thread.ofVirtual().start(() -> relay(false).relay());
            try {
                other.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });

        assertThat(sent).isEmpty();
        assertThat(unpublished()).containsExactly("a", "b", "c");
    }
}
