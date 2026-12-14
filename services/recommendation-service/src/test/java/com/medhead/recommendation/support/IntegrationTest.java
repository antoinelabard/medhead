package com.medhead.recommendation.support;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.kafka.KafkaContainer;

/**
 * Base des tests qui démarrent le service : un Kafka et un OSRM réels (AD-17), démarrés une fois pour toute la suite,
 * aux mêmes images que Compose. Kafka est sans auto-création, ses topics créés depuis {@code infra/kafka/topics.yaml}
 * (AD-3) ; OSRM est l'image de données publiée par {@code .github/workflows/osrm-data.yml} (AD-8).
 */
public abstract class IntegrationTest {

    protected static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.4.0")
            .withEnv("KAFKA_AUTO_CREATE_TOPICS_ENABLE", "false");

    /** Image de données OSRM, à la même étiquette que {@code infra/osrm/Dockerfile} et Compose. */
    public static final String OSRM_IMAGE = "ghcr.io/antoinelabard/medhead-osrm-data:2026-01-01";

    protected static final GenericContainer<?> OSRM = new GenericContainer<>(OSRM_IMAGE)
            .withExposedPorts(5000)
            .waitingFor(Wait.forHttp("/nearest/v1/driving/-0.1276,51.5072").forStatusCode(200));

    static {
        OSRM.start();
        KAFKA.start();
        KafkaTopics.createDeclaredTopics(KAFKA.getBootstrapServers());
    }

    @DynamicPropertySource
    static void kafkaProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("medhead.recommendation-service.routing.url", IntegrationTest::osrmUrl);
        // Délai large en test : un premier appel à froid ne doit pas basculer sur le repli à vol d'oiseau.
        registry.add("medhead.recommendation-service.routing.timeout", () -> "5s");
        // De même pour la publication : le premier envoi à froid ne doit pas répondre « non demandée ». Le délai
        // réel de 50 ms est couvert par KafkaBedReservationPublisherTimeoutTest.
        registry.add("medhead.recommendation-service.reservation.publish-timeout", () -> "5s");
    }

    /** Adresse du conteneur OSRM. */
    public static String osrmUrl() {
        return "http://" + OSRM.getHost() + ":" + OSRM.getMappedPort(5000);
    }
}
