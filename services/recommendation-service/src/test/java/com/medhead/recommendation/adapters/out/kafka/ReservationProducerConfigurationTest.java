package com.medhead.recommendation.adapters.out.kafka;

import static org.assertj.core.api.Assertions.assertThat;

import com.medhead.recommendation.support.IntegrationTest;
import java.util.Map;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.ProducerFactory;

/**
 * Le producteur réellement construit par Spring respecte AD-5 : idempotent, accusé de tous les réplicas, et jamais
 * bloqué au-delà du délai de publication (ici 5 s, la valeur des tests).
 */
@SpringBootTest
class ReservationProducerConfigurationTest extends IntegrationTest {

    @Autowired
    private ProducerFactory<?, ?> producerFactory;

    @Autowired
    private ReservationProperties reservation;

    @Test
    void producerIsIdempotentWaitsForAllReplicasAndBlocksNoLongerThanThePublishTimeout() {
        Map<String, Object> config = producerFactory.getConfigurationProperties();

        assertThat(String.valueOf(config.get(ProducerConfig.ACKS_CONFIG))).isIn("all", "-1");
        assertThat(String.valueOf(config.get(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG))).isEqualTo("true");
        assertThat(Long.parseLong(String.valueOf(config.get(ProducerConfig.MAX_BLOCK_MS_CONFIG))))
                .isEqualTo(reservation.publishTimeout().toMillis());
    }
}
