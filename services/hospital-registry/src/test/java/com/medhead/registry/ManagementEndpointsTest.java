package com.medhead.registry;

import static org.assertj.core.api.Assertions.assertThat;

import com.medhead.registry.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.client.RestClient;

/**
 * Démarre le service réel (PostgreSQL et Kafka en Testcontainers) et vérifie ses sondes et métriques sur le port
 * de gestion, distinct du port applicatif ; la readiness inclut la base.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {"management.server.port=0",
        // Aucun consommateur des demandes : seul BedReservationCycleTest décide celles qu'il publie.
        "spring.kafka.listener.auto-startup=false"})
class ManagementEndpointsTest extends IntegrationTest {

    @LocalServerPort
    private int serverPort;

    @LocalManagementPort
    private int managementPort;

    private final RestClient client = RestClient.builder()
            .defaultStatusHandler(HttpStatusCode::isError, (request, response) -> { })
            .build();

    @ParameterizedTest
    @ValueSource(strings = {"/actuator/health/liveness", "/actuator/health/readiness"})
    void probesAreUpOnTheManagementPort(String path) {
        var response = client.get().uri("http://localhost:" + managementPort + path).retrieve().toEntity(String.class);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).contains("\"status\":\"UP\"");
    }

    @Test
    void metricsAreExposedOnTheManagementPort() {
        var response = client.get().uri("http://localhost:" + managementPort + "/actuator/metrics")
                .retrieve().toEntity(String.class);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).contains("jvm.memory.used");
    }

    @Test
    void actuatorIsNotServedOnTheApplicationPort() {
        assertThat(managementPort).isNotEqualTo(serverPort);
        var response = client.get().uri("http://localhost:" + serverPort + "/actuator/health")
                .retrieve().toEntity(String.class);

        assertThat(response.getStatusCode().value()).isEqualTo(404);
    }
}
