package com.medhead.registry.adapters;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.medhead.registry.application.port.BedReservationPort;
import com.medhead.registry.application.port.HospitalImportPort;
import com.medhead.registry.domain.BedReservationRequest;
import com.medhead.registry.domain.Hospital;
import com.medhead.registry.support.Contracts;
import com.medhead.registry.support.IntegrationTest;
import com.medhead.registry.support.TopicRecords;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Réapprovisionnement des profils {@code test} et {@code load} (AD-18) : après une confirmation, la capacité
 * décrémentée puis la capacité initiale du dernier import entrent dans l'outbox, dans cet ordre. Le consommateur
 * reste arrêté dans ce contexte : les demandes publiées sur Kafka restent décidées sans réapprovisionnement.
 */
@SpringBootTest(properties = {
        "medhead.hospital-registry.reservations.bed-replenish=true",
        "spring.kafka.listener.auto-startup=false"})
class BedReplenishTest extends IntegrationTest {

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
    void aConfirmationPublishesTheDecrementThenRestoresTheImportedCapacity() {
        Hospital hospital = Hospital.of("replenish-" + UUID.randomUUID(), "Hôpital d'essai", 51.5, -0.12, 2,
                Set.of("cardiology"));
        hospitalImport.importHospitals(List.of(hospital));

        reservations.process(new BedReservationRequest(UUID.randomUUID(), UUID.randomUUID(), hospital.id()));

        List<String> outbox = jdbc.sql("""
                        SELECT topic || ' ' || coalesce(payload ->> 'version', '-') || ' '
                               || coalesce(payload ->> 'availableBeds', '-')
                        FROM outbox WHERE message_key = :key ORDER BY sequence""")
                .param("key", hospital.id().toString())
                .query(String.class).list();
        assertThat(outbox).containsExactly(
                "medhead.hospitals.hospital-profile-changed.v1 1 -",
                "medhead.beds.hospital-capacity-changed.v1 1 2",
                "medhead.beds.bed-reservation-confirmed.v1 - -",
                "medhead.beds.hospital-capacity-changed.v1 2 1",
                "medhead.beds.hospital-capacity-changed.v1 3 2");
        assertThat(jdbc.sql("SELECT available_beds || '/' || capacity_version FROM hospital WHERE id = :id")
                .param("id", hospital.id().value()).query(String.class).single()).isEqualTo("2/3");

        // Le relais publie les trois capacités dans l'ordre de l'outbox, conformes au schéma.
        List<String> published = await().atMost(Duration.ofSeconds(30)).until(() -> TopicRecords
                        .all(KAFKA.getBootstrapServers(), "medhead.beds.hospital-capacity-changed.v1").stream()
                        .filter(r -> r.key().equals(hospital.id().toString()))
                        .map(r -> {
                            JsonNode payload = jsonMapper.readTree(r.value());
                            assertThat(Contracts.eventSchema("hospital-capacity-changed.v1").validate(payload))
                                    .isEmpty();
                            return payload.get("version").asLong() + "/" + payload.get("availableBeds").asInt();
                        })
                        .toList(),
                records -> records.size() == 3);
        assertThat(published).containsExactly("1/2", "2/1", "3/2");
        assertThat(listeners.getListenerContainer("bed-reservations").isRunning()).isFalse();
    }
}
