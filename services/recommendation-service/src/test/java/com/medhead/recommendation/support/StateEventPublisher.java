package com.medhead.recommendation.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Publie des états d'hôpitaux sur les topics d'état comme le fait {@code hospital-registry} : CloudEvents binaire,
 * clé {@code hospitalId}, payload validé contre son JSON Schema de {@code contracts/events/} avant l'envoi (AD-4).
 */
public final class StateEventPublisher implements AutoCloseable {

    public static final String PROFILE = "medhead.hospitals.hospital-profile-changed.v1";
    public static final String CAPACITY = "medhead.beds.hospital-capacity-changed.v1";

    /** Versions croissantes d'un appel à l'autre, même entre exécutions sur un même Kafka. */
    private static final AtomicLong VERSIONS = new AtomicLong(Instant.now().toEpochMilli() * 1_000);

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final KafkaProducer<String, String> producer;

    public StateEventPublisher(String bootstrapServers) {
        producer = new KafkaProducer<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                ProducerConfig.ACKS_CONFIG, "all",
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class));
    }

    /** Identifiant dérivé du code métier, comme {@code HospitalId.fromCode} du registre (AD-18). */
    public static UUID hospitalId(String code) {
        return UUID.nameUUIDFromBytes(("medhead:hospital:" + code).getBytes(StandardCharsets.UTF_8));
    }

    /** Prochaine version, supérieure à toutes celles déjà publiées par cette JVM. */
    public static long nextVersion() {
        return VERSIONS.incrementAndGet();
    }

    /**
     * Publie profil et capacité de chaque hôpital du jeu {@code contracts/fixtures/<name>.json}.
     *
     * @return identifiants des hôpitaux publiés
     */
    public List<UUID> publishFixture(String name) {
        List<Map<String, Object>> hospitals = jsonMapper.readValue(
                Contracts.DIR.resolve("fixtures").resolve(name + ".json").toFile(), new TypeReference<>() {
                });
        List<UUID> ids = new java.util.ArrayList<>();
        for (Map<String, Object> h : hospitals) {
            UUID id = hospitalId((String) h.get("code"));
            ids.add(id);
            profile(id, nextVersion(), (String) h.get("name"), ((Number) h.get("latitude")).doubleValue(),
                    ((Number) h.get("longitude")).doubleValue(), (List<?>) h.get("specialties"));
            capacity(id, nextVersion(), ((Number) h.get("availableBeds")).intValue());
        }
        return ids;
    }

    public void profile(UUID id, long version, String name, double latitude, double longitude, List<?> specialties) {
        send(PROFILE, id, Map.of("hospitalId", id.toString(), "version", version, "name", name,
                "latitude", latitude, "longitude", longitude, "specialties", specialties), "hospital-profile-changed.v1");
    }

    public void capacity(UUID id, long version, int availableBeds) {
        send(CAPACITY, id, Map.of("hospitalId", id.toString(), "version", version, "availableBeds", availableBeds),
                "hospital-capacity-changed.v1");
    }

    /** Envoie un message brut, sans validation, par exemple un tombstone ({@code value} nul). */
    public void raw(String topic, String key, String value, String ceType) {
        ProducerRecord<String, String> record = new ProducerRecord<>(topic, key, value);
        record.headers().add("ce_specversion", "1.0".getBytes(StandardCharsets.UTF_8));
        record.headers().add("ce_id", UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
        record.headers().add("ce_source", "/services/hospital-registry".getBytes(StandardCharsets.UTF_8));
        record.headers().add("ce_type", ceType.getBytes(StandardCharsets.UTF_8));
        try {
            producer.send(record).get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (ExecutionException e) {
            throw new IllegalStateException(e);
        }
    }

    private void send(String topic, UUID id, Map<String, Object> payload, String schema) {
        JsonNode json = jsonMapper.valueToTree(payload);
        assertThat(Contracts.eventSchema(schema).validate(json)).as("payload conforme à %s", schema).isEmpty();
        raw(topic, id.toString(), jsonMapper.writeValueAsString(json), topic);
    }

    @Override
    public void close() {
        producer.close();
    }
}
