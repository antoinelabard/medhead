package com.medhead.recommendation.adapters.in.kafka;

import com.medhead.recommendation.application.UpdateLocalView;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.PartitionInfo;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.WakeupException;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Adaptateur entrant : alimente la copie locale depuis les topics d'état (AD-7). Toutes les partitions sont
 * assignées ({@code assign}, sans {@code group.id} ni offset validé) et relues depuis le début à chaque démarrage,
 * sur un fil dédié. La copie est prête quand chaque partition a atteint l'offset de fin relevé au démarrage ; si
 * Kafka est injoignable, le fil réessaie et la copie reste non prête.
 */
@Component
class HospitalStateConsumer implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(HospitalStateConsumer.class);
    private static final Duration POLL_TIMEOUT = Duration.ofMillis(500);
    private static final Duration RETRY_DELAY = Duration.ofSeconds(2);

    private final Map<String, Object> consumerConfig;
    private final StateRecordHandler handler;

    private volatile boolean running;
    private volatile boolean caughtUp;
    private volatile KafkaConsumer<String, String> consumer;
    private Thread thread;

    HospitalStateConsumer(KafkaProperties kafkaProperties, UpdateLocalView updateLocalView, JsonMapper jsonMapper) {
        Map<String, Object> config = new HashMap<>(kafkaProperties.buildConsumerProperties());
        config.remove(ConsumerConfig.GROUP_ID_CONFIG);
        config.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        config.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        config.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        this.consumerConfig = Map.copyOf(config);
        this.handler = new StateRecordHandler(updateLocalView, jsonMapper);
    }

    /** Vrai une fois la copie locale rattrapée ; ne redevient jamais faux. */
    boolean isCaughtUp() {
        return caughtUp;
    }

    @Override
    public void start() {
        running = true;
        thread = Thread.ofPlatform().name("local-view-consumer").daemon().start(this::run);
    }

    @Override
    public void stop() {
        running = false;
        KafkaConsumer<String, String> current = consumer;
        if (current != null) {
            current.wakeup();
        }
        if (thread != null) {
            try {
                thread.join(Duration.ofSeconds(10));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    private void run() {
        while (running) {
            try (KafkaConsumer<String, String> kafka = new KafkaConsumer<>(consumerConfig)) {
                consumer = kafka;
                if (!running) {
                    return;
                }
                consume(kafka);
            } catch (WakeupException e) {
                return;
            } catch (RuntimeException e) {
                log.warn("Local view consumer failed, retrying in {}: {}", RETRY_DELAY, e.getMessage());
                sleep();
            } finally {
                consumer = null;
            }
        }
    }

    private void consume(KafkaConsumer<String, String> kafka) {
        List<TopicPartition> partitions = new ArrayList<>();
        for (String topic : StateTopics.ALL) {
            List<PartitionInfo> infos = kafka.partitionsFor(topic);
            if (infos == null || infos.isEmpty()) {
                throw new IllegalStateException("Topic not available: " + topic);
            }
            infos.forEach(p -> partitions.add(new TopicPartition(topic, p.partition())));
        }
        kafka.assign(partitions);
        kafka.seekToBeginning(partitions);
        CatchUpTracker tracker = new CatchUpTracker(kafka.endOffsets(partitions));
        log.info("Local view consuming {} partitions from the beginning", partitions.size());
        while (running) {
            for (ConsumerRecord<String, String> record : kafka.poll(POLL_TIMEOUT)) {
                handler.handle(record);
            }
            if (!caughtUp && tracker.isCaughtUp(kafka::position)) {
                caughtUp = true;
                log.info("Local view caught up");
            }
        }
    }

    private void sleep() {
        try {
            Thread.sleep(RETRY_DELAY);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            running = false;
        }
    }
}
