package com.medhead.recommendation.support;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import tools.jackson.databind.JsonNode;
import tools.jackson.dataformat.yaml.YAMLMapper;

/**
 * Crée dans un Kafka de test les topics déclarés dans {@code infra/kafka/topics.yaml}, seule déclaration (AD-3).
 */
public final class KafkaTopics {

    public static final Path TOPICS_FILE =
            Path.of(System.getProperty("medhead.infra.dir", "../../infra"), "kafka", "topics.yaml");

    private KafkaTopics() {
    }

    /** Topics déclarés, avec partitions, facteur de réplication et configuration. */
    public static List<NewTopic> declaredTopics() {
        JsonNode root = YAMLMapper.builder().build().readTree(TOPICS_FILE.toFile());
        List<NewTopic> topics = new ArrayList<>();
        for (JsonNode topic : root.get("topics")) {
            NewTopic newTopic = new NewTopic(topic.get("name").asString(), topic.get("partitions").asInt(),
                    (short) topic.get("replicationFactor").asInt());
            Map<String, String> config = new java.util.HashMap<>();
            topic.path("config").properties().forEach(e -> config.put(e.getKey(), e.getValue().asString()));
            topics.add(newTopic.configs(config));
        }
        return topics;
    }

    /** Crée les topics déclarés qui n'existent pas encore. */
    public static void createDeclaredTopics(String bootstrapServers) {
        try (Admin admin = Admin.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers))) {
            Set<String> existing = admin.listTopics().names().get();
            List<NewTopic> missing = declaredTopics().stream().filter(t -> !existing.contains(t.name())).toList();
            admin.createTopics(missing).all().get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (ExecutionException e) {
            throw new IllegalStateException("Cannot create declared Kafka topics", e);
        }
    }
}
