package com.medhead.registry.adapters.out.persistence;

import com.medhead.registry.domain.BedReservationConfirmed;
import com.medhead.registry.domain.BedReservationRejected;
import com.medhead.registry.domain.HospitalCapacityChanged;
import com.medhead.registry.domain.HospitalProfileChanged;
import com.medhead.registry.domain.RegistryEvent;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Écrit les événements du registre dans l'outbox, dans la transaction courante (AD-6). Chaque événement reçoit son
 * identifiant CloudEvents à l'insertion ; le payload suit le JSON Schema de {@code contracts/events/} (AD-4).
 */
@Component
class OutboxWriter {

    static final String PROFILE_TOPIC = "medhead.hospitals.hospital-profile-changed.v1";
    static final String CAPACITY_TOPIC = "medhead.beds.hospital-capacity-changed.v1";
    static final String CONFIRMED_TOPIC = "medhead.beds.bed-reservation-confirmed.v1";
    static final String REJECTED_TOPIC = "medhead.beds.bed-reservation-rejected.v1";

    private final JdbcClient jdbc;
    private final JsonMapper jsonMapper;

    OutboxWriter(JdbcClient jdbc, JsonMapper jsonMapper) {
        this.jdbc = jdbc;
        this.jsonMapper = jsonMapper;
    }

    void append(List<? extends RegistryEvent> events) {
        for (RegistryEvent event : events) {
            jdbc.sql("""
                            INSERT INTO outbox (event_id, topic, message_key, payload)
                            VALUES (:eventId, :topic, :key, CAST(:payload AS jsonb))""")
                    .param("eventId", UUID.randomUUID())
                    .param("topic", topicOf(event))
                    .param("key", event.hospitalId().toString())
                    .param("payload", jsonMapper.writeValueAsString(payloadOf(event)))
                    .update();
        }
    }

    private static String topicOf(RegistryEvent event) {
        return switch (event) {
            case HospitalProfileChanged ignored -> PROFILE_TOPIC;
            case HospitalCapacityChanged ignored -> CAPACITY_TOPIC;
            case BedReservationConfirmed ignored -> CONFIRMED_TOPIC;
            case BedReservationRejected ignored -> REJECTED_TOPIC;
        };
    }

    /** Payload en camelCase, mêmes noms que l'OpenAPI et le JSON Schema ; dates ISO-8601 UTC. */
    private static Map<String, Object> payloadOf(RegistryEvent event) {
        Map<String, Object> payload = new LinkedHashMap<>();
        switch (event) {
            case HospitalProfileChanged profile -> {
                payload.put("hospitalId", profile.hospitalId().toString());
                payload.put("version", profile.version());
                payload.put("name", profile.name());
                payload.put("latitude", profile.latitude());
                payload.put("longitude", profile.longitude());
                payload.put("specialties", profile.specialties());
            }
            case HospitalCapacityChanged capacity -> {
                payload.put("hospitalId", capacity.hospitalId().toString());
                payload.put("version", capacity.version());
                payload.put("availableBeds", capacity.availableBeds());
            }
            case BedReservationConfirmed confirmed -> {
                payload.put("recommendationId", confirmed.recommendationId().toString());
                payload.put("hospitalId", confirmed.hospitalId().toString());
                payload.put("decidedAt", confirmed.decidedAt().toString());
            }
            case BedReservationRejected rejected -> {
                payload.put("recommendationId", rejected.recommendationId().toString());
                payload.put("hospitalId", rejected.hospitalId().toString());
                payload.put("reason", rejected.reason().code());
                payload.put("decidedAt", rejected.decidedAt().toString());
            }
        }
        return payload;
    }
}
