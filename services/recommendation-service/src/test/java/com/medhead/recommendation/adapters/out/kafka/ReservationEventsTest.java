package com.medhead.recommendation.adapters.out.kafka;

import static com.medhead.recommendation.support.Dispatcher.dispatcher;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.medhead.recommendation.application.UpdateLocalView;
import com.medhead.recommendation.domain.GeoPoint;
import com.medhead.recommendation.domain.HospitalCapacity;
import com.medhead.recommendation.domain.HospitalProfile;
import com.medhead.recommendation.support.Contracts;
import com.medhead.recommendation.support.IntegrationTest;
import com.medhead.recommendation.support.StateEventPublisher;
import com.medhead.recommendation.support.TopicReader;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Publication des demandes de réservation avec un Kafka réel (AD-4, AD-5) : un événement conforme pour chaque
 * recommandation, aucun pour un refus. L'hôpital de ce test a une spécialité qu'aucun autre test n'utilise.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ReservationEventsTest extends IntegrationTest {

    private static final String TOPIC = KafkaBedReservationPublisher.TOPIC;
    private static final UUID HOSPITAL = UUID.randomUUID();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UpdateLocalView updateLocalView;

    @Autowired
    private MeterRegistry meters;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @BeforeEach
    void seedAHospital() {
        long version = StateEventPublisher.nextVersion();
        updateLocalView.profileChanged(new HospitalProfile(HOSPITAL, version, "Hôpital du test des réservations",
                new GeoPoint(51.5600, -0.0700), Set.of("occupational-medicine")));
        updateLocalView.capacityChanged(new HospitalCapacity(HOSPITAL, version, 3));
    }

    private JsonNode recommend(String specialty, double latitude, double longitude, int expectedStatus) throws Exception {
        var response = mockMvc.perform(post("/api/v1/recommendations").with(dispatcher())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"specialty\":\"%s\",\"latitude\":%s,\"longitude\":%s}".formatted(specialty, latitude,
                        longitude))).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(expectedStatus);
        return jsonMapper.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        var header = record.headers().lastHeader(name);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }

    @Test
    void eachRecommendationPublishesAConformingReservationRequest() throws Exception {
        JsonNode response = recommend("occupational-medicine", 51.5610, -0.0710, 200);

        assertThat(response.get("reservation").asString()).isEqualTo("requested");
        String recommendationId = response.get("recommendationId").asString();
        List<ConsumerRecord<String, String>> events = TopicReader.readAll(KAFKA.getBootstrapServers(), TOPIC).stream()
                .filter(r -> r.value() != null && r.value().contains(recommendationId)).toList();
        assertThat(events).singleElement().satisfies(record -> {
            assertThat(record.key()).isEqualTo(HOSPITAL.toString());
            assertThat(header(record, "ce_specversion")).isEqualTo("1.0");
            assertThat(header(record, "ce_type")).isEqualTo(TOPIC);
            assertThat(header(record, "ce_source")).isEqualTo("/services/recommendation-service");
            assertThat(UUID.fromString(header(record, "ce_id"))).isNotNull();
            JsonNode payload = jsonMapper.readTree(record.value());
            assertThat(Contracts.eventSchema("bed-reservation-requested.v1").validate(payload)).isEmpty();
            assertThat(payload.get("hospitalId").asString()).isEqualTo(HOSPITAL.toString());
            assertThat(payload.get("specialty").asString()).isEqualTo("occupational-medicine");
            assertThat(OffsetDateTime.parse(payload.get("requestedAt").asString()).getOffset().getTotalSeconds())
                    .isZero();
            assertThat(record.value()).doesNotContain("51.56").doesNotContain("0.071").doesNotContain("latitude");
        });
    }

    @Test
    void refusalsPublishNothing() throws Exception {
        recommend("occupational-medicine", 51.5610, -0.0710, 200);
        await().atMost(Duration.ofSeconds(5)).until(() -> TopicReader.count(KAFKA.getBootstrapServers(), TOPIC) > 0);
        long before = TopicReader.count(KAFKA.getBootstrapServers(), TOPIC);

        recommend("made-up-specialty", 51.5610, -0.0710, 422);
        recommend("occupational-medicine", 48.85, 2.35, 422);
        recommend("paediatric-cardiology", 51.5610, -0.0710, 422);

        await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(3))
                .until(() -> TopicReader.count(KAFKA.getBootstrapServers(), TOPIC) == before);
    }

    @Test
    void theFailureCounterIsRegistered() {
        assertThat(meters.find(KafkaBedReservationPublisher.FAILURES).tag("service", "recommendation-service")
                .counter()).isNotNull();
    }
}
