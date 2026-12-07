package com.medhead.registry.adapters.out.outbox;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Relais de l'outbox vers Kafka (AD-6) : un seul relais actif, garanti par un verrou consultatif PostgreSQL,
 * envoie les lignes non publiées dans l'ordre de séquence, attend l'accusé de Kafka puis marque la ligne publiée.
 * Au premier échec, le cycle s'arrête pour ne jamais publier une ligne avant celles qui la précèdent ;
 * le cycle suivant reprend à la première ligne non publiée. Les événements sont en CloudEvents 1.0, mode binaire
 * (AD-4) : en-têtes {@code ce_*}, corps JSON.
 */
@Component
class OutboxRelay {

    /** Clé du verrou consultatif réservé au relais de l'outbox. */
    static final long RELAY_LOCK_KEY = 0x6d65_6468_6f75_7462L;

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

    @Scheduled(fixedDelayString = "${medhead.hospital-registry.outbox.poll-interval}")
    void relay() {
        try {
            transactions.executeWithoutResult(status -> relayBatch());
        } catch (RuntimeException e) {
            log.warn("Outbox relay cycle failed, retrying on next cycle: {}", e.getMessage());
        }
    }

    /**
     * Publie au plus un lot de lignes, dans une transaction qui détient le verrou du relais.
     *
     * @return nombre de lignes publiées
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
        int published = 0;
        for (OutboxRow row : rows) {
            try {
                kafka.send(toRecord(row)).get(properties.sendTimeout().toMillis(), TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception e) {
                log.warn("Outbox row {} not published, stopping this cycle: {}", row.sequence(), e.getMessage());
                break;
            }
            jdbc.sql("UPDATE outbox SET published_at = now() WHERE sequence = :sequence")
                    .param("sequence", row.sequence())
                    .update();
            published++;
        }
        return published;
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
