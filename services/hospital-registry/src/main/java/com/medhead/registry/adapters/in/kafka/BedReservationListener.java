package com.medhead.registry.adapters.in.kafka;

import com.medhead.registry.application.port.BedReservationPort;
import com.medhead.registry.domain.BedReservationConfirmed;
import com.medhead.registry.domain.BedReservationDecision;
import com.medhead.registry.domain.BedReservationRejected;
import com.medhead.registry.domain.BedReservationRequest;
import com.medhead.registry.domain.HospitalId;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Optional;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Adaptateur entrant : consomme les demandes de réservation en groupe {@code hospital-registry} (AD-5), une fois
 * l'application prête ({@link ReservationListenerStarter}), par {@link ReservationConsumerProperties#concurrency()}
 * consommateurs qui se partagent les partitions : chaque partition n'est lue que par un consommateur, demande après
 * demande, ce qui garde l'ordre des demandes d'un même hôpital. Un message
 * illisible (sans {@code ce_id} valide, d'un autre type ou au payload non conforme) est journalisé sans son contenu
 * puis ignoré ; toute autre erreur remonte au gestionnaire d'erreurs, qui retente la demande sans la perdre.
 */
@Component
class BedReservationListener {

    static final String TOPIC = "medhead.beds.bed-reservation-requested.v1";
    static final String LISTENER_ID = "bed-reservations";

    private static final Logger log = LoggerFactory.getLogger(BedReservationListener.class);

    private final BedReservationPort reservations;
    private final JsonMapper jsonMapper;

    BedReservationListener(BedReservationPort reservations, JsonMapper jsonMapper) {
        this.reservations = reservations;
        this.jsonMapper = jsonMapper;
    }

    @KafkaListener(id = LISTENER_ID, topics = TOPIC, autoStartup = "false",
            groupId = "${medhead.hospital-registry.reservations.group-id}",
            concurrency = "${medhead.hospital-registry.reservations.concurrency}")
    void onRequest(ConsumerRecord<String, String> record) {
        Optional<BedReservationRequest> request = parse(record);
        if (request.isEmpty()) {
            log.warn("Unreadable bed reservation request ignored (partition {}, offset {})",
                    record.partition(), record.offset());
            return;
        }
        Optional<BedReservationDecision> decision = reservations.process(request.get());
        if (decision.isEmpty()) {
            log.info("Duplicate bed reservation request {} ignored", request.get().eventId());
            return;
        }
        switch (decision.get()) {
            case BedReservationConfirmed confirmed -> log.info("Bed reservation {} confirmed for hospital {}",
                    confirmed.recommendationId(), confirmed.hospitalId());
            case BedReservationRejected rejected -> log.info("Bed reservation {} rejected for hospital {}: {}",
                    rejected.recommendationId(), rejected.hospitalId(), rejected.reason().code());
        }
    }

    /** Demande conforme à {@code bed-reservation-requested.v1} et à l'enveloppe CloudEvents, sinon vide. */
    private Optional<BedReservationRequest> parse(ConsumerRecord<String, String> record) {
        try {
            String ceId = header(record, "ce_id");
            if (!"1.0".equals(header(record, "ce_specversion")) || !TOPIC.equals(header(record, "ce_type"))
                    || ceId == null || record.value() == null) {
                return Optional.empty();
            }
            JsonNode payload = jsonMapper.readTree(record.value());
            if (!payload.path("specialty").isString() || payload.path("specialty").asString().isBlank()) {
                return Optional.empty();
            }
            Instant.parse(text(payload, "requestedAt"));
            return Optional.of(new BedReservationRequest(uuid(ceId), uuid(text(payload, "recommendationId")),
                    new HospitalId(uuid(text(payload, "hospitalId")))));
        } catch (JacksonException | IllegalArgumentException | DateTimeParseException e) {
            return Optional.empty();
        }
    }

    private static String text(JsonNode payload, String field) {
        JsonNode node = payload.path(field);
        if (!node.isString()) {
            throw new IllegalArgumentException("Missing or non-textual field " + field);
        }
        return node.asString();
    }

    /** UUID sous sa forme canonique seulement ({@link UUID#fromString} accepte {@code 1-2-3-4-5}). */
    private static UUID uuid(String value) {
        UUID uuid = UUID.fromString(value);
        if (!uuid.toString().equalsIgnoreCase(value)) {
            throw new IllegalArgumentException("Non-canonical UUID");
        }
        return uuid;
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        Header header = record.headers().lastHeader(name);
        return header == null || header.value() == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }
}
