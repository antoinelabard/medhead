package com.medhead.registry.adapters;

import static com.medhead.registry.support.TopicRecords.header;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.medhead.registry.application.port.BedReservationPort;
import com.medhead.registry.application.port.HospitalImportPort;
import com.medhead.registry.domain.BedReservationConfirmed;
import com.medhead.registry.domain.BedReservationDecision;
import com.medhead.registry.domain.BedReservationRequest;
import com.medhead.registry.domain.Hospital;
import com.medhead.registry.domain.HospitalId;
import com.medhead.registry.support.Contracts;
import com.medhead.registry.support.IntegrationTest;
import com.medhead.registry.support.TopicRecords;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.apache.kafka.common.serialization.StringSerializer;
import org.apache.kafka.common.utils.Utils;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer;
import org.springframework.kafka.listener.MessageListenerContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Cycle de réservation avec PostgreSQL et Kafka réels (AD-5, AD-6) : la demande publiée sur Kafka est décidée par
 * le registre, qui publie sa décision puis la nouvelle capacité, conformes aux JSON Schema. Chaque test enregistre
 * son propre hôpital pour ne pas modifier le jeu {@code scenario} des autres tests.
 *
 * <p>Le consommateur tourne à 6 (une partition chacun) dans un groupe propre à cette classe. Les autres classes
 * d'intégration, dont les contextes restent en cache, ne démarrent pas le leur
 * ({@code spring.kafka.listener.auto-startup=false}) : les décisions comptées ici viennent de ces 6 consommateurs.
 */
@SpringBootTest(properties = {
        "medhead.hospital-registry.fixtures=classpath:fixtures/scenario.json",
        "medhead.hospital-registry.outbox.poll-interval=50ms",
        "medhead.hospital-registry.reservations.group-id=" + BedReservationCycleTest.GROUP,
        "medhead.hospital-registry.reservations.concurrency=6"})
class BedReservationCycleTest extends IntegrationTest {

    static final String GROUP = "hospital-registry-cycle-test";
    private static final String LISTENER_ID = "bed-reservations";
    private static final int PARTITIONS = 6;

    private static final String REQUESTED = "medhead.beds.bed-reservation-requested.v1";
    private static final String CONFIRMED = "medhead.beds.bed-reservation-confirmed.v1";
    private static final String REJECTED = "medhead.beds.bed-reservation-rejected.v1";
    private static final String CAPACITY = "medhead.beds.hospital-capacity-changed.v1";
    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    @Autowired
    private HospitalImportPort hospitalImport;

    @Autowired
    private BedReservationPort reservations;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private KafkaListenerEndpointRegistry listeners;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void aConfirmationIsPublishedThenTheDecrementedCapacity() {
        HospitalId hospital = hospitalWithBeds(2);
        UUID recommendationId = UUID.randomUUID();

        request(UUID.randomUUID(), recommendationId, hospital);

        ConsumerRecord<String, String> confirmed = awaitDecision(CONFIRMED, recommendationId);
        assertCloudEvent(confirmed, CONFIRMED, "bed-reservation-confirmed.v1", hospital);
        ConsumerRecord<String, String> capacity = await().atMost(TIMEOUT).until(
                () -> lastCapacity(hospital), r -> r.isPresent() && version(r.get()) == 2).orElseThrow();
        assertCloudEvent(capacity, CAPACITY, "hospital-capacity-changed.v1", hospital);
        assertThat(jsonMapper.readTree(capacity.value()).get("availableBeds").asInt()).isEqualTo(1);
        assertThat(availableBeds(hospital)).isEqualTo(1);
    }

    @Test
    void aHospitalWithoutBedRejectsWithoutCapacityChange() {
        HospitalId hospital = hospitalWithBeds(0);
        UUID recommendationId = UUID.randomUUID();

        request(UUID.randomUUID(), recommendationId, hospital);

        ConsumerRecord<String, String> rejected = awaitDecision(REJECTED, recommendationId);
        assertCloudEvent(rejected, REJECTED, "bed-reservation-rejected.v1", hospital);
        assertThat(jsonMapper.readTree(rejected.value()).get("reason").asString()).isEqualTo("no-bed-available");
        awaitOutboxDrained();
        assertThat(lastCapacity(hospital)).hasValueSatisfying(r -> assertThat(version(r)).isEqualTo(1));
        assertThat(availableBeds(hospital)).isZero();
    }

    @Test
    void anUnknownHospitalIsRejected() {
        HospitalId unknown = new HospitalId(UUID.randomUUID());
        UUID recommendationId = UUID.randomUUID();

        request(UUID.randomUUID(), recommendationId, unknown);

        ConsumerRecord<String, String> rejected = awaitDecision(REJECTED, recommendationId);
        assertCloudEvent(rejected, REJECTED, "bed-reservation-rejected.v1", unknown);
        assertThat(jsonMapper.readTree(rejected.value()).get("reason").asString()).isEqualTo("unknown-hospital");
    }

    @Test
    void aDuplicateRequestIsDecidedOnlyOnce() {
        HospitalId hospital = hospitalWithBeds(3);
        UUID eventId = UUID.randomUUID();
        UUID duplicated = UUID.randomUUID();
        UUID next = UUID.randomUUID();

        request(eventId, duplicated, hospital);
        request(eventId, duplicated, hospital);
        // Même clé, même partition : une fois celle-ci décidée, les deux précédentes l'ont été.
        request(UUID.randomUUID(), next, hospital);

        awaitDecision(CONFIRMED, next);
        assertThat(decisions(CONFIRMED, duplicated)).hasSize(1);
        assertThat(availableBeds(hospital)).isEqualTo(1);
    }

    @Test
    void anUnreadableRequestIsSkippedWithoutBlockingTheNextOnes() {
        HospitalId hospital = hospitalWithBeds(1);
        UUID garbageEventId = UUID.randomUUID();
        UUID valid = UUID.randomUUID();

        try (KafkaProducer<String, String> producer = producer()) {
            producer.send(new ProducerRecord<>(REQUESTED, hospital.toString(), "{\"recommendationId\": 42}"));
            ProducerRecord<String, String> notJson = new ProducerRecord<>(REQUESTED, hospital.toString(), "{oops");
            cloudEventHeaders(notJson, garbageEventId);
            producer.send(notJson);
            // En-têtes valides, payload non conforme au schéma : spécialité absente, UUID non canonique.
            ProducerRecord<String, String> noSpecialty = new ProducerRecord<>(REQUESTED, hospital.toString(),
                    jsonMapper.writeValueAsString(Map.of("recommendationId", UUID.randomUUID().toString(),
                            "hospitalId", hospital.toString(), "requestedAt", Instant.now().toString())));
            cloudEventHeaders(noSpecialty, UUID.randomUUID());
            producer.send(noSpecialty);
            ProducerRecord<String, String> lenientUuid = new ProducerRecord<>(REQUESTED, hospital.toString(),
                    jsonMapper.writeValueAsString(Map.of("recommendationId", "1-2-3-4-5",
                            "hospitalId", hospital.toString(), "specialty", "cardiology",
                            "requestedAt", Instant.now().toString())));
            cloudEventHeaders(lenientUuid, UUID.randomUUID());
            producer.send(lenientUuid);
        }
        request(UUID.randomUUID(), valid, hospital);

        awaitDecision(CONFIRMED, valid);
        assertThat(jdbc.sql("SELECT count(*) FROM processed_event WHERE event_id = :id")
                .param("id", garbageEventId).query(Long.class).single()).isZero();
        // Seule la demande valide a pris le lit : les trois messages précédents ont été écartés.
        assertThat(availableBeds(hospital)).isZero();
        assertThat(decisions(REJECTED, valid)).isEmpty();
    }

    @Test
    void sixConsumersDecideRequestsOfDistinctHospitalsInParallel() {
        // Un hôpital par partition, cinq lits et cinq demandes chacun.
        List<HospitalId> hospitals = IntStream.range(0, PARTITIONS).mapToObj(p -> hospitalOnPartition(p, 5)).toList();
        ConcurrentMessageListenerContainer<?, ?> container = reservationContainer();
        await().atMost(TIMEOUT).untilAsserted(() -> {
            assertThat(container.getContainers()).hasSize(PARTITIONS);
            assertThat(container.getContainers()).allSatisfy(consumer ->
                    assertThat(consumer.getAssignedPartitions()).hasSize(1));
        });

        List<UUID> recommendations = new ArrayList<>();
        try (KafkaProducer<String, String> producer = producer()) {
            for (int i = 0; i < 5; i++) {
                for (HospitalId hospital : hospitals) {
                    UUID recommendationId = UUID.randomUUID();
                    recommendations.add(recommendationId);
                    send(producer, UUID.randomUUID(), recommendationId, hospital);
                }
            }
        }

        await().atMost(TIMEOUT).until(() -> decidedInOutbox(recommendations) == recommendations.size());
        assertThat(rejectedInOutbox(recommendations)).isZero();
        assertThat(hospitals).allSatisfy(hospital -> assertThat(availableBeds(hospital)).isZero());
    }

    @Test
    void theListenerAndThePortConfirmExactlyAsManyRequestsAsBeds() throws Exception {
        HospitalId hospital = hospitalWithBeds(5);
        List<UUID> byKafka = IntStream.range(0, 10).mapToObj(i -> UUID.randomUUID()).toList();
        List<Callable<Optional<BedReservationDecision>>> byPort = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            byPort.add(() -> reservations.process(
                    new BedReservationRequest(UUID.randomUUID(), UUID.randomUUID(), hospital)));
        }

        // Dix demandes par Kafka pendant que dix autres passent par le port : les conflits de version entre le
        // consommateur et ces appels sont réessayés, sans jamais descendre sous zéro.
        long confirmedByPort;
        try (ExecutorService executor = Executors.newFixedThreadPool(10);
             KafkaProducer<String, String> producer = producer()) {
            byKafka.forEach(recommendationId -> send(producer, UUID.randomUUID(), recommendationId, hospital));
            producer.flush();
            confirmedByPort = 0;
            for (Future<Optional<BedReservationDecision>> future : executor.invokeAll(byPort)) {
                if (future.get().orElseThrow() instanceof BedReservationConfirmed) {
                    confirmedByPort++;
                }
            }
        }

        await().atMost(TIMEOUT).until(() -> decidedInOutbox(byKafka) == byKafka.size());
        long confirmedByKafka = byKafka.size() - rejectedInOutbox(byKafka);
        assertThat(confirmedByKafka + confirmedByPort).isEqualTo(5);
        assertThat(availableBeds(hospital)).isZero();
        assertThat(jdbc.sql("SELECT capacity_version FROM hospital WHERE id = :id").param("id", hospital.value())
                .query(Long.class).single()).isEqualTo(6);
    }

    @Test
    void requestsOfAHospitalAreDecidedInTheirOrder() {
        HospitalId hospital = hospitalWithBeds(10);
        List<UUID> inOrder = IntStream.range(0, 20).mapToObj(i -> UUID.randomUUID()).toList();

        try (KafkaProducer<String, String> producer = producer()) {
            inOrder.forEach(recommendationId -> send(producer, UUID.randomUUID(), recommendationId, hospital));
        }

        await().atMost(TIMEOUT).until(() -> decidedInOutbox(inOrder) == inOrder.size());
        List<String> decided = jdbc.sql("""
                        SELECT topic, payload->>'recommendationId' AS recommendation FROM outbox
                        WHERE message_key = :key AND topic IN (:topics) ORDER BY sequence""")
                .param("key", hospital.toString())
                .param("topics", List.of(CONFIRMED, REJECTED))
                .query((rs, n) -> rs.getString("recommendation") + (rs.getString("topic").equals(CONFIRMED)
                        ? " confirmed" : " rejected"))
                .list();
        List<String> expected = IntStream.range(0, inOrder.size())
                .mapToObj(i -> inOrder.get(i) + (i < 10 ? " confirmed" : " rejected")).toList();
        assertThat(decided).containsExactlyElementsOf(expected);
    }

    @Test
    void aRequestReplayedAfterARebalanceIsDecidedOnlyOnce() {
        HospitalId hospital = hospitalWithBeds(3);
        UUID replayed = UUID.randomUUID();
        RecordMetadata sent = request(UUID.randomUUID(), replayed, hospital);
        awaitDecision(CONFIRMED, replayed);
        TopicPartition partition = new TopicPartition(REQUESTED, sent.partition());

        // Rééquilibrage : consommateurs arrêtés, offset du groupe ramené avant la demande déjà décidée, puis reprise.
        MessageListenerContainer container = listeners.getListenerContainer(LISTENER_ID);
        container.stop();
        try (Admin admin = admin()) {
            await().atMost(TIMEOUT).ignoreExceptions().untilAsserted(() -> admin.alterConsumerGroupOffsets(GROUP,
                    Map.of(partition, new OffsetAndMetadata(sent.offset()))).all().get());
        } finally {
            container.start();
        }
        UUID next = UUID.randomUUID();
        request(UUID.randomUUID(), next, hospital);

        // Même partition : une fois celle-ci décidée, la demande rejouée l'a été avant elle.
        awaitDecision(CONFIRMED, next);
        assertThat(decisions(CONFIRMED, replayed)).hasSize(1);
        assertThat(availableBeds(hospital)).isEqualTo(1);
    }

    @Test
    void aFailedTransactionLeavesTheOffsetUncommittedAndTheRequestIsRetried() throws Exception {
        HospitalId failing = hospitalOnPartition(0, 1);
        HospitalId other = hospitalOnPartition(1, 1);
        UUID failingEvent = UUID.randomUUID();
        UUID failingRecommendation = UUID.randomUUID();
        UUID otherRecommendation = UUID.randomUUID();
        // Base indisponible pour cette seule demande : l'enregistrement de son identifiant échoue.
        jdbc.sql("""
                CREATE OR REPLACE FUNCTION fail_reservation_for_test() RETURNS trigger AS $$
                BEGIN
                    IF NEW.event_id = '%s' THEN RAISE EXCEPTION 'database unavailable for this request'; END IF;
                    RETURN NEW;
                END $$ LANGUAGE plpgsql""".formatted(failingEvent)).update();
        jdbc.sql("""
                CREATE TRIGGER fail_reservation_for_test BEFORE INSERT ON processed_event
                FOR EACH ROW EXECUTE FUNCTION fail_reservation_for_test()""").update();
        try {
            RecordMetadata sent = request(failingEvent, failingRecommendation, failing);
            request(UUID.randomUUID(), otherRecommendation, other);

            // L'autre partition avance pendant que la demande en échec est retentée (une fois par seconde).
            awaitDecision(CONFIRMED, otherRecommendation);
            Thread.sleep(3000);
            assertThat(decisions(CONFIRMED, failingRecommendation)).isEmpty();
            assertThat(availableBeds(failing)).isEqualTo(1);
            try (Admin admin = admin()) {
                OffsetAndMetadata committed = admin.listConsumerGroupOffsets(GROUP)
                        .partitionsToOffsetAndMetadata().get()
                        .get(new TopicPartition(REQUESTED, sent.partition()));
                assertThat(committed == null ? 0 : committed.offset()).isLessThanOrEqualTo(sent.offset());
            }
        } finally {
            jdbc.sql("DROP TRIGGER fail_reservation_for_test ON processed_event").update();
            jdbc.sql("DROP FUNCTION fail_reservation_for_test()").update();
        }

        awaitDecision(CONFIRMED, failingRecommendation);
        assertThat(decisions(CONFIRMED, failingRecommendation)).hasSize(1);
        assertThat(availableBeds(failing)).isZero();
    }

    @Test
    void concurrentRequestsNeverGoBelowZeroBeds() throws Exception {
        HospitalId hospital = hospitalWithBeds(3);
        List<Callable<Optional<BedReservationDecision>>> requests = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            requests.add(() -> reservations.process(
                    new BedReservationRequest(UUID.randomUUID(), UUID.randomUUID(), hospital)));
        }

        List<BedReservationDecision> decisions = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(10)) {
            for (Future<Optional<BedReservationDecision>> future : executor.invokeAll(requests)) {
                decisions.add(future.get().orElseThrow());
            }
        }

        assertThat(decisions).filteredOn(BedReservationConfirmed.class::isInstance).hasSize(3);
        assertThat(availableBeds(hospital)).isZero();
        assertThat(jdbc.sql("SELECT capacity_version FROM hospital WHERE id = :id").param("id", hospital.value())
                .query(Long.class).single()).isEqualTo(4);
    }

    private HospitalId hospitalWithBeds(int beds) {
        Hospital hospital = Hospital.of("reservation-" + UUID.randomUUID(), "Hôpital d'essai", 51.5, -0.12, beds,
                Set.of("cardiology"));
        hospitalImport.importHospitals(List.of(hospital));
        return hospital.id();
    }

    /** Hôpital enregistré dont la clé tombe sur cette partition du topic des demandes (partitionneur par défaut). */
    private HospitalId hospitalOnPartition(int partition, int beds) {
        while (true) {
            Hospital hospital = Hospital.of("reservation-" + UUID.randomUUID(), "Hôpital d'essai", 51.5, -0.12, beds,
                    Set.of("cardiology"));
            byte[] key = hospital.id().toString().getBytes(StandardCharsets.UTF_8);
            if (Utils.toPositive(Utils.murmur2(key)) % PARTITIONS == partition) {
                hospitalImport.importHospitals(List.of(hospital));
                return hospital.id();
            }
        }
    }

    private ConcurrentMessageListenerContainer<?, ?> reservationContainer() {
        return (ConcurrentMessageListenerContainer<?, ?>) listeners.getListenerContainer(LISTENER_ID);
    }

    private RecordMetadata request(UUID eventId, UUID recommendationId, HospitalId hospital) {
        try (KafkaProducer<String, String> producer = producer()) {
            return send(producer, eventId, recommendationId, hospital);
        }
    }

    /** Envoi accusé : les demandes d'une même clé arrivent dans l'ordre des appels. */
    private RecordMetadata send(KafkaProducer<String, String> producer, UUID eventId, UUID recommendationId,
                                HospitalId hospital) {
        Map<String, String> payload = Map.of("recommendationId", recommendationId.toString(),
                "hospitalId", hospital.toString(), "specialty", "cardiology",
                "requestedAt", Instant.now().toString());
        String value = jsonMapper.writeValueAsString(payload);
        assertThat(Contracts.eventSchema("bed-reservation-requested.v1").validate(jsonMapper.readTree(value)))
                .isEmpty();
        ProducerRecord<String, String> record = new ProducerRecord<>(REQUESTED, hospital.toString(), value);
        cloudEventHeaders(record, eventId);
        try {
            return producer.send(record).get();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static Admin admin() {
        return Admin.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers()));
    }

    /** Décisions écrites dans l'outbox pour ces recommandations, confirmées ou rejetées. */
    private long decidedInOutbox(List<UUID> recommendations) {
        return outboxDecisions(recommendations, List.of(CONFIRMED, REJECTED));
    }

    private long rejectedInOutbox(List<UUID> recommendations) {
        return outboxDecisions(recommendations, List.of(REJECTED));
    }

    private long outboxDecisions(List<UUID> recommendations, List<String> topics) {
        return jdbc.sql("""
                        SELECT count(*) FROM outbox
                        WHERE topic IN (:topics) AND payload->>'recommendationId' IN (:recommendations)""")
                .param("topics", topics)
                .param("recommendations", recommendations.stream().map(UUID::toString).toList())
                .query(Long.class).single();
    }

    private static void cloudEventHeaders(ProducerRecord<String, String> record, UUID eventId) {
        Map.of("ce_specversion", "1.0", "ce_id", eventId.toString(), "ce_source", "/services/recommendation-service",
                        "ce_type", REQUESTED, "content-type", "application/json")
                .forEach((name, value) -> record.headers().add(
                        new RecordHeader(name, value.getBytes(StandardCharsets.UTF_8))));
    }

    private static KafkaProducer<String, String> producer() {
        return new KafkaProducer<>(Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class));
    }

    private ConsumerRecord<String, String> awaitDecision(String topic, UUID recommendationId) {
        return await().atMost(TIMEOUT).until(() -> decisions(topic, recommendationId), r -> !r.isEmpty()).getFirst();
    }

    private List<ConsumerRecord<String, String>> decisions(String topic, UUID recommendationId) {
        return TopicRecords.all(KAFKA.getBootstrapServers(), topic).stream()
                .filter(r -> jsonMapper.readTree(r.value()).get("recommendationId").asString()
                        .equals(recommendationId.toString()))
                .toList();
    }

    private Optional<ConsumerRecord<String, String>> lastCapacity(HospitalId hospital) {
        List<ConsumerRecord<String, String>> records = TopicRecords.all(KAFKA.getBootstrapServers(), CAPACITY)
                .stream().filter(r -> r.key().equals(hospital.toString())).toList();
        return records.isEmpty() ? Optional.empty() : Optional.of(records.getLast());
    }

    private long version(ConsumerRecord<String, String> record) {
        return jsonMapper.readTree(record.value()).get("version").asLong();
    }

    private int availableBeds(HospitalId hospital) {
        return jdbc.sql("SELECT available_beds FROM hospital WHERE id = :id").param("id", hospital.value())
                .query(Integer.class).single();
    }

    private void awaitOutboxDrained() {
        await().atMost(TIMEOUT).until(() -> jdbc.sql(
                "SELECT count(*) FROM outbox WHERE published_at IS NULL").query(Long.class).single() == 0);
    }

    private void assertCloudEvent(ConsumerRecord<String, String> record, String topic, String schema,
                                  HospitalId hospital) {
        assertThat(record.key()).isEqualTo(hospital.toString());
        assertThat(header(record, "ce_specversion")).isEqualTo("1.0");
        assertThat(header(record, "ce_type")).isEqualTo(topic);
        assertThat(header(record, "ce_source")).isEqualTo("/services/hospital-registry");
        assertThat(UUID.fromString(header(record, "ce_id"))).isNotNull();
        assertThat(OffsetDateTime.parse(header(record, "ce_time")).getOffset().getTotalSeconds()).isZero();
        JsonNode payload = jsonMapper.readTree(record.value());
        assertThat(payload.get("hospitalId").asString()).isEqualTo(hospital.toString());
        assertThat(Contracts.eventSchema(schema).validate(payload)).isEmpty();
    }
}
