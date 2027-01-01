package com.medhead.registry.adapters.in.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ReservationConsumerPropertiesTest {

    @ParameterizedTest
    @ValueSource(ints = {1, 6})
    void acceptsOneConsumerUpToOnePerPartition(int concurrency) {
        assertThat(new ReservationConsumerProperties(concurrency).concurrency()).isEqualTo(concurrency);
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 7})
    void refusesNoConsumerOrMoreConsumersThanPartitions(int concurrency) {
        assertThatIllegalArgumentException().isThrownBy(() -> new ReservationConsumerProperties(concurrency))
                .withMessageContaining("concurrency");
    }
}
