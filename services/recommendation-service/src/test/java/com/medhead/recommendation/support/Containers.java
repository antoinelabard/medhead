package com.medhead.recommendation.support;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.kafka.KafkaContainer;

/**
 * Définition unique des conteneurs de test, aux mêmes images que Compose. Sans bloc statique : l'utiliser ne démarre
 * pas les conteneurs partagés d'{@link IntegrationTest}.
 */
public final class Containers {

    /** Image de données OSRM, à la même étiquette que {@code infra/osrm/Dockerfile} et Compose. */
    public static final String OSRM_IMAGE = "ghcr.io/antoinelabard/medhead-osrm-data:2026-12-14.1";

    private Containers() {
    }

    /** Nouveau Kafka, non démarré, comme en Compose : sans auto-création de topics (AD-3). */
    public static KafkaContainer newKafka() {
        return new KafkaContainer("apache/kafka:4.4.0").withEnv("KAFKA_AUTO_CREATE_TOPICS_ENABLE", "false");
    }

    /** Nouvel OSRM, non démarré, sur l'image de données publiée (AD-8). */
    public static GenericContainer<?> newOsrm() {
        return new GenericContainer<>(OSRM_IMAGE)
                .withExposedPorts(5000)
                .waitingFor(Wait.forHttp("/nearest/v1/driving/-0.1276,51.5072").forStatusCode(200));
    }

    /** Adresse d'un conteneur OSRM démarré. */
    public static String osrmUrl(GenericContainer<?> osrm) {
        return "http://" + osrm.getHost() + ":" + osrm.getMappedPort(5000);
    }
}
