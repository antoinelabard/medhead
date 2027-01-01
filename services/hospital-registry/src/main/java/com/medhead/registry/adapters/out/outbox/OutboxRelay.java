package com.medhead.registry.adapters.out.outbox;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Relais de l'outbox vers Kafka (AD-6) : un seul relais actif, garanti par un verrou consultatif PostgreSQL,
 * envoie les lignes non publiées dans l'ordre de séquence et ne marque une ligne publiée qu'après l'accusé de Kafka.
 *
 * Un lot est envoyé en entier sans attendre chaque accusé (le producteur idempotent garde l'ordre par partition),
 * puis les accusés sont attendus ensemble, au plus {@code send-timeout}. Seul le préfixe accusé sans trou, dans
 * l'ordre de séquence, est marqué publié, en une instruction : une ligne en échec ou sans accusé et toutes celles qui
 * la suivent dans le lot repartent au cycle suivant, dans l'ordre, même si certaines ont été accusées (doublons
 * possibles sur Kafka, avec le même {@code id} CloudEvents). Un lot plein enchaîne aussitôt sur le suivant, pendant
 * au plus {@link #CHAIN_BUDGET}, pour laisser passer les autres tâches du planificateur partagé.
 *
 * Les événements sont en CloudEvents 1.0, mode binaire (AD-4) : en-têtes {@code ce_*}, corps JSON.
 */
@Component
class OutboxRelay {

    /** Clé du verrou consultatif réservé au relais de l'outbox. */
    static final long RELAY_LOCK_KEY = 0x6d65_6468_6f75_7462L;

    /** Durée au-delà de laquelle un cycle cesse d'enchaîner les lots pleins ; le suivant reprend après l'intervalle. */
    static final Duration CHAIN_BUDGET = Duration.ofSeconds(2);

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private static final String SOURCE = "/services/hospital-registry";

    private final JdbcClient jdbc;
    private final TransactionTemplate transactions;
    private final KafkaTemplate<String, String> kafka;
    private final OutboxRelayProperties properties;

    OutboxRelay(JdbcClient jdbc, TransactionTemplate transactions, KafkaTemplate<String, String> kafka,
                OutboxRelayProperties properties) {
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.kafka = kafka;
        this.properties = properties;
    }

    /** Un cycle : des lots successifs, chacun dans sa transaction, tant qu'ils sont pleins et dans le budget. */
    @Scheduled(fixedDelayString = "${medhead.hospital-registry.outbox.poll-interval}")
    void relay() {
        long deadline = System.nanoTime() + CHAIN_BUDGET.toNanos();
        try {
            Integer published;
            do {
                published = transactions.execute(status -> relayBatch());
            } while (published != null && published == properties.batchSize()
                    && System.nanoTime() < deadline && !Thread.currentThread().isInterrupted());
        } catch (RuntimeException e) {
            log.warn("Outbox relay cycle failed, retrying on next cycle: {}", e.getMessage());
        }
    }

    /**
     * Publie au plus un lot de lignes, dans une transaction qui détient le verrou du relais.
     *
     * @return nombre de lignes marquées publiées
     */
    int relayBatch() {
        Boolean locked = jdbc.sql("SELECT pg_try_advisory_xact_lock(:key)")
                .param("key", RELAY_LOCK_KEY)
                .query(Boolean.class)
                .single();
        if (!Boolean.TRUE.equals(locked)) {
            return 0;
        }
        List<OutboxRow> rows = jdbc.sql("""
                        SELECT sequence, event_id, topic, message_key, payload::text AS payload, created_at
                        FROM outbox WHERE published_at IS NULL ORDER BY sequence LIMIT :limit""")
                .param("limit", properties.batchSize())
                .query((rs, n) -> new OutboxRow(rs.getLong("sequence"), rs.getObject("event_id", UUID.class),
                        rs.getString("topic"), rs.getString("message_key"), rs.getString("payload"),
                        rs.getObject("created_at", OffsetDateTime.class)))
                .list();
        if (rows.isEmpty()) {
            return 0;
        }
        List<Long> acknowledged = awaitAcknowledgedPrefix(rows, send(rows));
        if (!acknowledged.isEmpty()) {
            jdbc.sql("UPDATE outbox SET published_at = now() WHERE sequence IN (:sequences)")
                    .param("sequences", acknowledged)
                    .update();
        }
        return acknowledged.size();
    }

    /** Envoie les lignes dans l'ordre sans attendre les accusés ; s'arrête au premier envoi refusé par le producteur. */
    private List<CompletableFuture<SendResult<String, String>>> send(List<OutboxRow> rows) {
        List<CompletableFuture<SendResult<String, String>>> sends = new ArrayList<>(rows.size());
        for (OutboxRow row : rows) {
            try {
                sends.add(kafka.send(toRecord(row)));
            } catch (RuntimeException e) {
                log.warn("Outbox row {} not sent, stopping this batch: {}", row.sequence(), e.getMessage());
                break;
            }
        }
        return sends;
    }

    /**
     * Attend les accusés dans l'ordre de séquence, tous dans le même délai {@code send-timeout}.
     *
     * @return séquences du préfixe accusé sans trou
     */
    private List<Long> awaitAcknowledgedPrefix(List<OutboxRow> rows,
                                               List<CompletableFuture<SendResult<String, String>>> sends) {
        long deadline = System.nanoTime() + properties.sendTimeout().toNanos();
        List<Long> acknowledged = new ArrayList<>(sends.size());
        for (int i = 0; i < sends.size(); i++) {
            long sequence = rows.get(i).sequence();
            try {
                sends.get(i).get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception e) {
                log.warn("Outbox row {} not acknowledged, it and the {} rows after it in this batch will be retried: {}",
                        sequence, rows.size() - i - 1, e.toString());
                break;
            }
            acknowledged.add(sequence);
        }
        return acknowledged;
    }

    private static ProducerRecord<String, String> toRecord(OutboxRow row) {
        ProducerRecord<String, String> record = new ProducerRecord<>(row.topic(), row.messageKey(), row.payload());
        header(record, "ce_specversion", "1.0");
        header(record, "ce_id", row.eventId().toString());
        header(record, "ce_source", SOURCE);
        header(record, "ce_type", row.topic());
        header(record, "ce_time", row.createdAt().withOffsetSameInstant(ZoneOffset.UTC)
                .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
        if (row.payload() != null) {
            header(record, "content-type", "application/json");
        }
        return record;
    }

    private static void header(ProducerRecord<String, String> record, String name, String value) {
        record.headers().add(new RecordHeader(name, value.getBytes(StandardCharsets.UTF_8)));
    }

    private record OutboxRow(long sequence, UUID eventId, String topic, String messageKey, String payload,
                             OffsetDateTime createdAt) {
    }
}
