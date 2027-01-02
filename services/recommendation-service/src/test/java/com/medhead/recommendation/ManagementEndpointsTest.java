package com.medhead.recommendation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;

import com.medhead.recommendation.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.client.RestClient;

/**
 * Vérifie les métriques (dont l'export Prometheus) et les sondes sur le port de gestion, et l'absence d'Actuator sur
 * le port applicatif.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = "management.server.port=0")
class ManagementEndpointsTest extends IntegrationTest {

    @LocalServerPort
    private int serverPort;

    @LocalManagementPort
    private int managementPort;

    private final RestClient client = RestClient.builder()
            .defaultStatusHandler(HttpStatusCode::isError, (request, response) -> { })
            .build();

    @Test
    void metricsAndReadinessAreExposedOnTheManagementPort() {
        var metrics = client.get().uri("http://localhost:" + managementPort + "/actuator/metrics")
                .retrieve().toEntity(String.class);
        // Prête une fois la copie locale rattrapée depuis Kafka (AD-7).
        var readiness = await().atMost(Duration.ofSeconds(30)).until(
                () -> client.get().uri("http://localhost:" + managementPort + "/actuator/health/readiness")
                        .retrieve().toEntity(String.class),
                r -> r.getStatusCode().value() == 200);

        assertThat(metrics.getStatusCode().value()).isEqualTo(200);
        assertThat(metrics.getBody()).contains("jvm.memory.used");
        assertThat(readiness.getStatusCode().value()).isEqualTo(200);
        assertThat(readiness.getBody()).contains("\"status\":\"UP\"");
    }

    @Test
    void prometheusExposesTheLatencyHistogramWithItsThresholdAndTheBusinessMetrics() {
        // Une requête sur le port applicatif crée la mesure http.server.requests.
        client.get().uri("http://localhost:" + serverPort + "/api/v1/specialties").retrieve().toBodilessEntity();

        var prometheus = await().atMost(Duration.ofSeconds(10)).until(
                () -> client.get().uri("http://localhost:" + managementPort + "/actuator/prometheus")
                        .retrieve().toEntity(String.class),
                r -> r.getStatusCode().value() == 200 && r.getBody() != null
                        && r.getBody().contains("http_server_requests_seconds_bucket{"));

        // Histogramme de latence avec le seuil de 200 ms (AD-15), métrique métier préfixée medhead_ avec son service.
        assertThat(prometheus.getBody())
                .containsPattern("(?m)^http_server_requests_seconds_bucket\\{[^}]*le=\"0\\.2\"[^}]*\\} ")
                .containsPattern(
                        "(?m)^medhead_reservation_publish_failures_total\\{[^}]*service=\"recommendation-service\"");
    }

    @Test
    void prometheusExposesTheOsrmCallHistogramAndTheRecommendationCounterWithoutCoordinates() {
        var prometheus = client.get().uri("http://localhost:" + managementPort + "/actuator/prometheus")
                .retrieve().toEntity(String.class);

        // Histogramme des appels à OSRM avec le seuil de 80 ms (AD-8), compteur des réponses par degraded et
        // reservation ; séries déclarées au démarrage, étiquettes sans coordonnée (AD-15).
        assertThat(prometheus.getStatusCode().value()).isEqualTo(200);
        assertThat(prometheus.getBody())
                .containsPattern("(?m)^medhead_routing_osrm_calls_seconds_bucket\\{outcome=\"ok\","
                        + "service=\"recommendation-service\",le=\"0\\.08\"\\} ")
                .containsPattern("(?m)^medhead_routing_osrm_calls_seconds_count\\{outcome=\"rejected\","
                        + "service=\"recommendation-service\"\\} ")
                .containsPattern("(?m)^medhead_recommendations_total\\{degraded=\"true\","
                        + "reservation=\"not-requested\",service=\"recommendation-service\"\\} ");
        assertThat(prometheus.getBody().lines().filter(line -> line.startsWith("medhead_")))
                .isNotEmpty()
                .allSatisfy(line -> assertThat(line.substring(line.indexOf('{') + 1, line.indexOf('}')).split(","))
                        .allSatisfy(label -> assertThat(label.substring(0, label.indexOf('=')))
                                .isIn("service", "outcome", "degraded", "reservation", "le")));
    }

    @Test
    void actuatorIsNotServedOnTheApplicationPort() {
        assertThat(managementPort).isNotEqualTo(serverPort);
        for (var path : new String[] {"/actuator/metrics", "/actuator/prometheus"}) {
            var response = client.get().uri("http://localhost:" + serverPort + path)
                    .retrieve().toEntity(String.class);

            assertThat(response.getStatusCode().value()).as(path).isEqualTo(404);
        }
    }
}
