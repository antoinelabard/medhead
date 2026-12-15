package com.medhead.recommendation.adapters.out.routing;

import static com.medhead.recommendation.support.Dispatcher.dispatcher;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.medhead.recommendation.domain.CandidateHospital;
import com.medhead.recommendation.domain.LocalHospitalView;
import com.medhead.recommendation.support.Containers;
import com.medhead.recommendation.support.KafkaTopics;
import com.medhead.recommendation.support.StateEventPublisher;
import com.medhead.recommendation.support.TopicReader;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.kafka.KafkaContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Panne d'un service factice (R8, AD-5, AD-8) : avec un Kafka et un OSRM dédiés, mis en pause pendant le test (un
 * conteneur figé ne répond plus, cas le plus coûteux en délai), la recommandation revient dans le délai, dégradée ou
 * avec une réservation non confirmée dans le délai, qui aboutit après la reprise de Kafka, puis redevient normale.
 * Délais réels : 80 ms pour OSRM, 50 ms pour la publication. Les conteneurs partagés du reste de la suite ne sont
 * jamais coupés. Le test vit dans le paquet de l'adaptateur OSRM pour lire l'état de son disjoncteur ; le premier test
 * doit être la première recommandation du contexte, d'où l'ordre fixé.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@ExtendWith(OutputCaptureExtension.class)
class ResilienceTest {

    private static final KafkaContainer KAFKA = Containers.newKafka();
    private static final GenericContainer<?> OSRM = Containers.newOsrm();
    /** Topic des demandes de réservation (AD-5), déclaré dans infra/kafka/topics.yaml. */
    private static final String RESERVATION_REQUESTED = "medhead.beds.bed-reservation-requested.v1";
    /** Budget de réponse d'une recommandation pendant une panne : délai OSRM et délai de publication, avec marge. */
    private static final Duration BUDGET = Duration.ofMillis(500);
    private static final String NEAR_FRED_BROOKS = "{\"specialty\":\"cardiology\",\"latitude\":51.499,"
            + "\"longitude\":-0.119}";

    static {
        OSRM.start();
        KAFKA.start();
        KafkaTopics.createDeclaredTopics(KAFKA.getBootstrapServers());
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("medhead.recommendation-service.routing.url", () -> Containers.osrmUrl(OSRM));
        registry.add("medhead.recommendation-service.routing.timeout", () -> "80ms");
        registry.add("medhead.recommendation-service.reservation.publish-timeout", () -> "50ms");
        registry.add("medhead.recommendation-service.routing.breaker-open-duration", () -> "1s");
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private LocalHospitalView view;

    @Autowired
    private MeterRegistry meterRegistry;

    @Autowired
    private OsrmTravelDistance osrm;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @BeforeEach
    void scenarioLoaded() {
        if (view.candidates().stream().anyMatch(h -> h.name().equals("Hôpital Fred Brooks"))) {
            return;
        }
        Set<UUID> published;
        try (StateEventPublisher publisher = new StateEventPublisher(KAFKA.getBootstrapServers())) {
            published = Set.copyOf(publisher.publishFixture("scenario"));
        }
        await().atMost(Duration.ofSeconds(20)).until(() -> view.candidates().stream()
                .map(CandidateHospital::hospitalId).filter(published::contains).count() == published.size());
    }

    @AfterEach
    void resume() {
        unpause(OSRM);
        unpause(KAFKA);
    }

    @Test
    @Order(1)
    void theFirstRecommendationAfterStartupUsesTheRoadThanksToTheWarmUp() throws Exception {
        JsonNode response = recommend();

        assertThat(response.get("degraded").asBoolean()).isFalse();
    }

    @Test
    @Order(2)
    void withOsrmFrozenRecommendationsAreDegradedWithinBudgetThenRecover() throws Exception {
        pause(OSRM);
        for (int i = 0; i < 8; i++) {
            long start = System.nanoTime();
            JsonNode response = recommend();
            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(BUDGET);
            assertThat(response.get("degraded").asBoolean()).isTrue();
            assertThat(response.get("hospital").get("name").asString()).isEqualTo("Hôpital Fred Brooks");
        }
        // Ouvert : les recommandations suivantes n'appellent plus OSRM (prouvé contre un faux serveur par
        // OsrmCircuitBreakerTest).
        assertThat(osrm.breakerState()).isEqualTo(CircuitBreaker.State.OPEN);

        unpause(OSRM);
        // Après la durée d'ouverture (1 s), les appels d'essai referment le disjoncteur.
        await().atMost(Duration.ofSeconds(15)).pollInterval(Duration.ofMillis(300))
                .until(() -> !recommend().get("degraded").asBoolean());
        recommend();
        assertThat(osrm.breakerState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test
    @Order(3)
    void withKafkaFrozenTheRecommendationIsReturnedNotRequestedWithinBudgetThenTheRequestStillLandsAndRecovers(
            CapturedOutput output) throws Exception {
        double failuresBefore = failures();
        pause(KAFKA);

        long start = System.nanoTime();
        JsonNode response = recommend();

        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(BUDGET);
        assertThat(response.get("hospital").get("name").asString()).isEqualTo("Hôpital Fred Brooks");
        assertThat(response.get("reservation").asString()).isEqualTo("not-requested");
        assertThat(failures()).isEqualTo(failuresBefore + 1);
        assertThat(output).contains("Bed reservation request not acknowledged in time")
                .doesNotContain("51.499").doesNotContain("cardiology");

        unpause(KAFKA);
        // not-requested = non confirmée dans le délai (R2, AD-5) : le producteur garde la demande et l'envoie à la
        // reprise, avant delivery.timeout.ms.
        String recommendationId = response.get("recommendationId").asString();
        await().atMost(Duration.ofSeconds(30)).pollInterval(Duration.ofMillis(500))
                .until(() -> TopicReader.readAll(KAFKA.getBootstrapServers(), RESERVATION_REQUESTED).stream()
                        .anyMatch(r -> r.value() != null
                                && recommendationId.equals(jsonMapper.readTree(r.value()).path("recommendationId")
                                        .asString(null))));
        await().atMost(Duration.ofSeconds(30)).pollInterval(Duration.ofMillis(500))
                .until(() -> recommend().get("reservation").asString().equals("requested"));
    }

    private JsonNode recommend() throws Exception {
        String body = mockMvc.perform(post("/api/v1/recommendations").with(dispatcher())
                        .contentType(MediaType.APPLICATION_JSON).content(NEAR_FRED_BROOKS))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return jsonMapper.readTree(body);
    }

    private double failures() {
        return meterRegistry.get("medhead.reservation.publish.failures").counter().count();
    }

    private static void pause(GenericContainer<?> container) {
        DockerClientFactory.instance().client().pauseContainerCmd(container.getContainerId()).exec();
    }

    private static void unpause(GenericContainer<?> container) {
        var docker = DockerClientFactory.instance().client();
        if (Boolean.TRUE.equals(docker.inspectContainerCmd(container.getContainerId()).exec().getState().getPaused())) {
            docker.unpauseContainerCmd(container.getContainerId()).exec();
        }
    }
}
