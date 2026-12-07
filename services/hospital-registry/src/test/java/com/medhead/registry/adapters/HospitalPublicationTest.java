package com.medhead.registry.adapters;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.medhead.registry.application.port.HospitalImportPort;
import com.medhead.registry.application.port.HospitalStore;
import com.medhead.registry.domain.RegisteredHospital;
import com.medhead.registry.domain.Hospital;
import com.medhead.registry.domain.HospitalId;
import com.medhead.registry.support.Contracts;
import com.medhead.registry.support.IntegrationTest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Parcours complet du registre avec PostgreSQL et Kafka réels : le jeu {@code scenario} est importé au démarrage,
 * relayé par l'outbox et publié sur les deux topics d'état en CloudEvents, conforme aux JSON Schema (AD-4, AD-6,
 * AD-18).
 */
@SpringBootTest(properties = {
        "medhead.hospital-registry.fixtures=classpath:fixtures/scenario.json",
        "medhead.hospital-registry.outbox.poll-interval=50ms"})
class HospitalPublicationTest extends IntegrationTest {

    private static final String PROFILE = "medhead.hospitals.hospital-profile-changed.v1";
    private static final String CAPACITY = "medhead.beds.hospital-capacity-changed.v1";
    private static final Set<UUID> SCENARIO_IDS = Set.of(HospitalId.fromCode("fred-brooks").value(),
            HospitalId.fromCode("julia-crusher").value(), HospitalId.fromCode("beverly-bashir").value());

    @Autowired
    private HospitalImportPort hospitalImport;

    @Autowired
    private HospitalStore hospitalStore;

    @Autowired
    private JdbcClient jdbc;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void scenarioIsPublishedOnBothStateTopicsAsValidCloudEvents() {
        awaitOutboxDrained();

        // Premier message de chaque hôpital : celui de l'import au démarrage, quel que soit l'ordre des tests.
        List<ConsumerRecord<String, String>> profiles = firstPerHospital(scenarioRecords(PROFILE));
        List<ConsumerRecord<String, String>> capacities = firstPerHospital(scenarioRecords(CAPACITY));

        assertThat(profiles).hasSize(3);
        assertThat(capacities).hasSize(3);
        for (ConsumerRecord<String, String> record : profiles) {
            assertCloudEvent(record, PROFILE, "hospital-profile-changed.v1");
        }
        for (ConsumerRecord<String, String> record : capacities) {
            assertCloudEvent(record, CAPACITY, "hospital-capacity-changed.v1");
        }
        assertThat(profiles).allSatisfy(r -> assertThat(jsonMapper.readTree(r.value()).get("version").asLong()).isEqualTo(1));
        assertThat(capacities).allSatisfy(r -> assertThat(jsonMapper.readTree(r.value()).get("version").asLong()).isEqualTo(1));
        JsonNode fredBrooks = payloadOf(profiles, "fred-brooks");
        assertThat(fredBrooks.get("name").asString()).isEqualTo("Hôpital Fred Brooks");
        assertThat(fredBrooks.get("version").asLong()).isEqualTo(1);
        assertThat(fredBrooks.get("specialties").toString()).isEqualTo("[\"cardiology\",\"immunology\"]");
        assertThat(payloadOf(capacities, "julia-crusher").get("availableBeds").asInt()).isZero();
    }

    @Test
    void reimportingTheSameScenarioPublishesNothing() {
        awaitOutboxDrained();
        long before = outboxRows();

        int changed = hospitalImport.importHospitals(scenarioHospitals(5));

        assertThat(changed).isZero();
        assertThat(outboxRows()).isEqualTo(before);
    }

    @Test
    void changedCapacityPublishesOnlyANewCapacityVersion() {
        awaitOutboxDrained();
        Hospital beverlyBashir = Hospital.of("beverly-bashir", "Hôpital Beverly Bashir", 51.4685, -0.0937, 4,
                Set.of("immunology", "diagnostic-neuropathology"));
        long profilesBefore = scenarioRecords(PROFILE).size();

        try {
            hospitalImport.importHospitals(List.of(beverlyBashir));
            awaitOutboxDrained();

            List<ConsumerRecord<String, String>> capacities = scenarioRecords(CAPACITY).stream()
                    .filter(r -> r.key().equals(HospitalId.fromCode("beverly-bashir").toString())).toList();
            JsonNode latest = jsonMapper.readTree(capacities.getLast().value());
            assertThat(latest.get("availableBeds").asInt()).isEqualTo(4);
            assertThat(latest.get("version").asLong()).isEqualTo(capacities.size());
            assertThat(scenarioRecords(PROFILE)).hasSize((int) profilesBefore);
        } finally {
            // Remet le scénario d'origine pour les autres tests, même si une assertion a échoué.
            hospitalImport.importHospitals(scenarioHospitals(5));
            awaitOutboxDrained();
        }
    }

    @Test
    void aConcurrentFirstRegistrationFailsInsteadOfResettingVersions() {
        awaitOutboxDrained();
        long before = outboxRows();
        Hospital fredBrooks = scenarioHospitals(5).getFirst();

        // Un second import qui n'aurait pas vu l'hôpital tenterait de l'enregistrer à nouveau en version 1.
        assertThatThrownBy(() -> hospitalStore.inTransaction(() -> {
            hospitalStore.save(RegisteredHospital.register(fredBrooks));
            return null;
        })).isInstanceOf(org.springframework.dao.DuplicateKeyException.class);

        assertThat(outboxRows()).isEqualTo(before);
        assertThat(hospitalStore.inTransaction(() -> hospitalStore.findByCodeForUpdate("fred-brooks")))
                .hasValueSatisfying(h -> assertThat(h.profileVersion()).isGreaterThanOrEqualTo(1));
    }

    private static List<ConsumerRecord<String, String>> firstPerHospital(List<ConsumerRecord<String, String>> records) {
        Map<String, ConsumerRecord<String, String>> first = new java.util.LinkedHashMap<>();
        records.forEach(r -> first.putIfAbsent(r.key(), r));
        return List.copyOf(first.values());
    }

    private List<Hospital> scenarioHospitals(int beverlyBashirBeds) {
        return List.of(
                Hospital.of("fred-brooks", "Hôpital Fred Brooks", 51.4980, -0.1186, 2, Set.of("cardiology", "immunology")),
                Hospital.of("julia-crusher", "Hôpital Julia Crusher", 51.5246, -0.1340, 0, Set.of("cardiology")),
                Hospital.of("beverly-bashir", "Hôpital Beverly Bashir", 51.4685, -0.0937, beverlyBashirBeds,
                        Set.of("immunology", "diagnostic-neuropathology")));
    }

    private void assertCloudEvent(ConsumerRecord<String, String> record, String topic, String schema) {
        assertThat(header(record, "ce_specversion")).isEqualTo("1.0");
        assertThat(header(record, "ce_type")).isEqualTo(topic);
        assertThat(header(record, "ce_source")).isEqualTo("/services/hospital-registry");
        assertThat(UUID.fromString(header(record, "ce_id"))).isNotNull();
        assertThat(OffsetDateTime.parse(header(record, "ce_time")).getOffset().getTotalSeconds()).isZero();
        assertThat(header(record, "content-type")).isEqualTo("application/json");
        JsonNode payload = jsonMapper.readTree(record.value());
        assertThat(payload.get("hospitalId").asString()).isEqualTo(record.key());
        assertThat(Contracts.eventSchema(schema).validate(payload)).isEmpty();
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        var header = record.headers().lastHeader(name);
        assertThat(header).as("header %s", name).isNotNull();
        return new String(header.value(), StandardCharsets.UTF_8);
    }

    private JsonNode payloadOf(List<ConsumerRecord<String, String>> records, String code) {
        String key = HospitalId.fromCode(code).toString();
        return jsonMapper.readTree(records.stream().filter(r -> r.key().equals(key)).findFirst().orElseThrow().value());
    }

    private void awaitOutboxDrained() {
        await().atMost(Duration.ofSeconds(30)).until(() -> jdbc.sql(
                "SELECT count(*) FROM outbox WHERE published_at IS NULL").query(Long.class).single() == 0);
    }

    private long outboxRows() {
        return jdbc.sql("SELECT count(*) FROM outbox").query(Long.class).single();
    }

    /** Tous les messages d'un topic, depuis le début, limités aux hôpitaux du scénario. */
    private static List<ConsumerRecord<String, String>> scenarioRecords(String topic) {
        Map<String, Object> config = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        List<ConsumerRecord<String, String>> records = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(config)) {
            List<TopicPartition> partitions = consumer.partitionsFor(topic).stream()
                    .map(p -> new TopicPartition(topic, p.partition())).toList();
            consumer.assign(partitions);
            consumer.seekToBeginning(partitions);
            Map<TopicPartition, Long> end = consumer.endOffsets(partitions);
            while (partitions.stream().anyMatch(p -> consumer.position(p) < end.get(p))) {
                consumer.poll(Duration.ofMillis(200)).forEach(records::add);
            }
        }
        records.sort(java.util.Comparator.comparingLong(ConsumerRecord::timestamp));
        return records.stream().filter(r -> SCENARIO_IDS.contains(UUID.fromString(r.key()))).toList();
    }
}
