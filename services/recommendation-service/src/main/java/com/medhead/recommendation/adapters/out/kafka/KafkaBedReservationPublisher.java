package com.medhead.recommendation.adapters.out.kafka;

import com.medhead.recommendation.application.port.BedReservationPublisher;
import com.medhead.recommendation.domain.BedReservationRequest;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Adaptateur sortant : publie {@code bed-reservation-requested} (AD-4, AD-5) en CloudEvents binaire, clé
 * {@code hospitalId}, par le producteur idempotent ({@code acks=all}) de Spring Kafka, et attend l'accusé dans le
 * délai de publication, blocage du producteur compris. Sans accusé dans ce délai, la demande est réputée non faite et
 * {@code medhead_reservation_publish_failures_total} augmente ; l'avertissement ne cite ni la demande ni son contenu.
 * Le chemin d'envoi est préchauffé au démarrage par {@link KafkaWarmUp}.
 */
@Component
class KafkaBedReservationPublisher implements BedReservationPublisher {

    static final String TOPIC = "medhead.beds.bed-reservation-requested.v1";
    static final String FAILURES = "medhead.reservation.publish.failures";

    private static final Logger log = LoggerFactory.getLogger(KafkaBedReservationPublisher.class);
    static final String SOURCE = "/services/recommendation-service";

    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper jsonMapper;
    private final ReservationProperties properties;
    private final Counter failures;

    KafkaBedReservationPublisher(KafkaTemplate<String, String> kafka, JsonMapper jsonMapper,
                                 ReservationProperties properties, MeterRegistry meterRegistry) {
        this.kafka = kafka;
        this.jsonMapper = jsonMapper;
        this.properties = properties;
        this.failures = Counter.builder(FAILURES)
                .description("Demandes de réservation sans accusé du bus dans le délai")
                .tag("service", "recommendation-service")
                .register(meterRegistry);
    }

    @Override
    public boolean publish(BedReservationRequest request) {
        long deadline = System.nanoTime() + properties.publishTimeout().toNanos();
        try {
            var sent = kafka.send(toRecord(request));
            long remaining = deadline - System.nanoTime();
            sent.get(Math.max(remaining, 0), TimeUnit.NANOSECONDS);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return failed(e);
        } catch (Exception e) {
            return failed(e);
        }
    }

    private boolean failed(Exception e) {
        failures.increment();
        log.warn("Bed reservation request not acknowledged in time ({})", e.getClass().getSimpleName());
        return false;
    }

    private ProducerRecord<String, String> toRecord(BedReservationRequest request) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("recommendationId", request.recommendationId().toString());
        payload.put("hospitalId", request.hospitalId().toString());
        payload.put("specialty", request.specialty());
        payload.put("requestedAt", utc(request.requestedAt()));
        ProducerRecord<String, String> record = new ProducerRecord<>(TOPIC, request.hospitalId().toString(),
                jsonMapper.writeValueAsString(payload));
        header(record, "ce_specversion", "1.0");
        header(record, "ce_id", UUID.randomUUID().toString());
        header(record, "ce_source", SOURCE);
        header(record, "ce_type", TOPIC);
        header(record, "ce_time", utc(request.requestedAt()));
        header(record, "content-type", "application/json");
        return record;
    }

    static String utc(Instant instant) {
        return DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(instant.atOffset(ZoneOffset.UTC));
    }

    static void header(ProducerRecord<String, String> record, String name, String value) {
        record.headers().add(new RecordHeader(name, value.getBytes(StandardCharsets.UTF_8)));
    }
}
