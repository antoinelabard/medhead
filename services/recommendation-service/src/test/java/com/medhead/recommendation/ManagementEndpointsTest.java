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
 * Vérifie les métriques et les sondes sur le port de gestion, et l'absence d'Actuator sur le port applicatif.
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
    void actuatorIsNotServedOnTheApplicationPort() {
        assertThat(managementPort).isNotEqualTo(serverPort);
        var response = client.get().uri("http://localhost:" + serverPort + "/actuator/metrics")
                .retrieve().toEntity(String.class);

        assertThat(response.getStatusCode().value()).isEqualTo(404);
    }
}
