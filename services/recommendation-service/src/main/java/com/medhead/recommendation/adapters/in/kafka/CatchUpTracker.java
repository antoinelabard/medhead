package com.medhead.recommendation.adapters.in.kafka;

import java.util.Map;
import java.util.function.ToLongFunction;
import org.apache.kafka.common.TopicPartition;

/**
 * Rattrapage de la copie locale (AD-7) : elle est prête quand, pour chaque partition, la position de lecture a
 * atteint l'offset de fin relevé au démarrage.
 */
final class CatchUpTracker {

    private final Map<TopicPartition, Long> endOffsetsAtStart;

    CatchUpTracker(Map<TopicPartition, Long> endOffsetsAtStart) {
        this.endOffsetsAtStart = Map.copyOf(endOffsetsAtStart);
    }

    boolean isCaughtUp(ToLongFunction<TopicPartition> position) {
        return endOffsetsAtStart.entrySet().stream()
                .allMatch(e -> position.applyAsLong(e.getKey()) >= e.getValue());
    }
}
