package com.medhead.recommendation.support;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.kafka.KafkaContainer;

/**
 * Base des tests qui démarrent le service : un Kafka réel (AD-17), démarré une fois pour toute la suite, à la même
 * version que Compose et sans auto-création ; les topics sont créés depuis {@code infra/kafka/topics.yaml} (AD-3).
 */
public abstract class IntegrationTest {

    protected static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.4.0")
            .withEnv("KAFKA_AUTO_CREATE_TOPICS_ENABLE", "false");

    static {
        KAFKA.start();
        KafkaTopics.createDeclaredTopics(KAFKA.getBootstrapServers());
    }

    @DynamicPropertySource
    static void kafkaProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }
}
