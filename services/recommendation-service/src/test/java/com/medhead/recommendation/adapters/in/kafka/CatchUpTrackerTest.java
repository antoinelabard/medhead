package com.medhead.recommendation.adapters.in.kafka;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;

class CatchUpTrackerTest {

    private static final TopicPartition P0 = new TopicPartition("t", 0);
    private static final TopicPartition P1 = new TopicPartition("t", 1);

    @Test
    void caughtUpOnlyWhenEveryPartitionReachedItsEndOffsetAtStart() {
        CatchUpTracker tracker = new CatchUpTracker(Map.of(P0, 3L, P1, 0L));

        assertThat(tracker.isCaughtUp(p -> p.equals(P0) ? 2 : 0)).isFalse();
        assertThat(tracker.isCaughtUp(p -> p.equals(P0) ? 3 : 0)).isTrue();
        assertThat(tracker.isCaughtUp(p -> p.equals(P0) ? 7 : 1)).isTrue();
    }

    @Test
    void emptyTopicsAreCaughtUpAtOnce() {
        assertThat(new CatchUpTracker(Map.of(P0, 0L, P1, 0L)).isCaughtUp(p -> 0)).isTrue();
    }
}
