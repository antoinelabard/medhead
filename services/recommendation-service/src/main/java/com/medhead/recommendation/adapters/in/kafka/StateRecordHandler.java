package com.medhead.recommendation.adapters.in.kafka;

import com.medhead.recommendation.application.UpdateLocalView;
import com.medhead.recommendation.domain.GeoPoint;
import com.medhead.recommendation.domain.HospitalCapacity;
import com.medhead.recommendation.domain.HospitalProfile;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Traduit un message d'un topic d'état en mise à jour de la copie locale. Un message illisible (clé ou JSON
 * invalide, champ manquant, {@code ce_type} absent ou différent du topic) est ignoré avec un avertissement qui ne cite pas son
 * contenu ; la consommation continue.
 */
class StateRecordHandler {

    private static final Logger log = LoggerFactory.getLogger(StateRecordHandler.class);

    private final UpdateLocalView updateLocalView;
    private final JsonMapper jsonMapper;

    StateRecordHandler(UpdateLocalView updateLocalView, JsonMapper jsonMapper) {
        this.updateLocalView = updateLocalView;
        this.jsonMapper = jsonMapper;
    }

    /**
     * Applique un message.
     *
     * @return vrai si le message a été appliqué ou ignoré comme plus ancien, faux s'il était illisible
     */
    boolean handle(ConsumerRecord<String, String> record) {
        try {
            apply(record);
            return true;
        } catch (RuntimeException e) {
            log.warn("Ignoring unreadable record {}-{}@{}: {}", record.topic(), record.partition(), record.offset(),
                    e.getClass().getSimpleName());
            return false;
        }
    }

    private void apply(ConsumerRecord<String, String> record) {
        String type = header(record, "ce_type");
        // Enveloppe CloudEvents binaire obligatoire (AD-4) : ce_type présent et égal au topic.
        if (!record.topic().equals(type)) {
            throw new IllegalArgumentException("Missing ce_type or ce_type does not match topic");
        }
        UUID hospitalId = UUID.fromString(record.key());
        boolean tombstone = record.value() == null;
        switch (record.topic()) {
            case StateTopics.PROFILE -> {
                if (tombstone) {
                    updateLocalView.profileRemoved(hospitalId);
                } else {
                    updateLocalView.profileChanged(profile(hospitalId, jsonMapper.readTree(record.value())));
                }
            }
            case StateTopics.CAPACITY -> {
                if (tombstone) {
                    updateLocalView.capacityRemoved(hospitalId);
                } else {
                    updateLocalView.capacityChanged(capacity(hospitalId, jsonMapper.readTree(record.value())));
                }
            }
            default -> throw new IllegalArgumentException("Unexpected topic");
        }
    }

    private static HospitalProfile profile(UUID key, JsonNode payload) {
        Set<String> specialties = new HashSet<>();
        required(payload, "specialties").forEach(s -> specialties.add(s.asString()));
        return new HospitalProfile(hospitalId(key, payload), required(payload, "version").asLong(),
                required(payload, "name").asString(),
                new GeoPoint(required(payload, "latitude").asDouble(), required(payload, "longitude").asDouble()),
                specialties);
    }

    private static HospitalCapacity capacity(UUID key, JsonNode payload) {
        return new HospitalCapacity(hospitalId(key, payload), required(payload, "version").asLong(),
                required(payload, "availableBeds").asInt());
    }

    /** La clé de partition et le payload désignent le même hôpital (AD-4). */
    private static UUID hospitalId(UUID key, JsonNode payload) {
        UUID id = UUID.fromString(required(payload, "hospitalId").asString());
        if (!id.equals(key)) {
            throw new IllegalArgumentException("hospitalId does not match the record key");
        }
        return id;
    }

    private static JsonNode required(JsonNode payload, String field) {
        JsonNode node = payload.get(field);
        if (node == null || node.isNull()) {
            throw new IllegalArgumentException("Missing field " + field);
        }
        return node;
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        Header header = record.headers().lastHeader(name);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }
}
