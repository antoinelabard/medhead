package com.medhead.registry.support;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Base des tests d'intégration : un PostgreSQL et un Kafka réels (AD-17), démarrés une fois pour toute la suite,
 * aux mêmes versions que Compose. Les topics sont créés depuis {@code infra/kafka/topics.yaml} (AD-3).
 */
public abstract class IntegrationTest {

    protected static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18.7-alpine");
    protected static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.4.0")
            // Comme en Compose (AD-3) : seul topics.yaml déclare les topics, rien n'est créé à la volée.
            .withEnv("KAFKA_AUTO_CREATE_TOPICS_ENABLE", "false");

    static {
        POSTGRES.start();
        KAFKA.start();
        KafkaTopics.createDeclaredTopics(KAFKA.getBootstrapServers());
    }

    @DynamicPropertySource
    static void containerProperties(DynamicPropertyRegistry registry) {
        registry.add("medhead.hospital-registry.db.write.url", POSTGRES::getJdbcUrl);
        registry.add("medhead.hospital-registry.db.write.username", POSTGRES::getUsername);
        registry.add("medhead.hospital-registry.db.write.password", POSTGRES::getPassword);
        registry.add("medhead.hospital-registry.db.read.url", POSTGRES::getJdbcUrl);
        registry.add("medhead.hospital-registry.db.read.username", POSTGRES::getUsername);
        registry.add("medhead.hospital-registry.db.read.password", POSTGRES::getPassword);
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }
}
