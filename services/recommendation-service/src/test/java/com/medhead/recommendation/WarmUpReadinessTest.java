package com.medhead.recommendation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.medhead.recommendation.support.Containers;
import com.medhead.recommendation.support.KafkaTopics;
import java.time.Duration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.kafka.KafkaContainer;

/**
 * Readiness et préchauffage (AD-7, AD-8) : avec un OSRM dédié figé dès le démarrage (injoignable dans le délai),
 * l'instance reste hors service sur le port de gestion, avec un avertissement sans coordonnées ; au retour d'OSRM,
 * le préchauffage réessayé en tâche de fond réussit et la readiness passe à UP. Délais réels : 80 ms et 50 ms.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = "management.server.port=0")
@ExtendWith(OutputCaptureExtension.class)
class WarmUpReadinessTest {

    private static final KafkaContainer KAFKA = Containers.newKafka();
    private static final GenericContainer<?> OSRM = Containers.newOsrm();

    static {
        OSRM.start();
        KAFKA.start();
        KafkaTopics.createDeclaredTopics(KAFKA.getBootstrapServers());
        DockerClientFactory.instance().client().pauseContainerCmd(OSRM.getContainerId()).exec();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("medhead.recommendation-service.routing.url", () -> Containers.osrmUrl(OSRM));
        registry.add("medhead.recommendation-service.routing.timeout", () -> "80ms");
        registry.add("medhead.recommendation-service.reservation.publish-timeout", () -> "50ms");
    }

    @LocalManagementPort
    private int managementPort;

    private final RestClient client = RestClient.builder()
            .defaultStatusHandler(HttpStatusCode::isError, (request, response) -> { })
            .build();

    @AfterAll
    static void resume() {
        unpauseOsrm();
    }

    @Test
    void outOfServiceWhileOsrmIsUnreachableThenUpOnceItIsBack(CapturedOutput output) {
        // Copie locale rattrapée (topics vides) et Kafka préchauffé : seul OSRM retient la readiness.
        await().atMost(Duration.ofSeconds(30)).until(() -> output.toString().contains("Kafka warmed up"));
        await().atMost(Duration.ofSeconds(15)).until(() -> output.toString().contains("OSRM not warmed up"));
        await().during(Duration.ofSeconds(3)).atMost(Duration.ofSeconds(5))
                .until(() -> readiness().getStatusCode().value() == 503);
        assertThat(readiness().getBody()).contains("OUT_OF_SERVICE");
        assertThat(output).doesNotContain("falling back to crow-flight").doesNotContain("/table/v1");

        unpauseOsrm();

        var ready = await().atMost(Duration.ofSeconds(30)).until(this::readiness,
                r -> r.getStatusCode().value() == 200);
        assertThat(ready.getBody()).contains("\"status\":\"UP\"");
        assertThat(output).contains("OSRM warmed up");
    }

    private ResponseEntity<String> readiness() {
        return client.get().uri("http://localhost:" + managementPort + "/actuator/health/readiness")
                .retrieve().toEntity(String.class);
    }

    private static void unpauseOsrm() {
        var docker = DockerClientFactory.instance().client();
        if (Boolean.TRUE.equals(docker.inspectContainerCmd(OSRM.getContainerId()).exec().getState().getPaused())) {
            docker.unpauseContainerCmd(OSRM.getContainerId()).exec();
        }
    }
}
