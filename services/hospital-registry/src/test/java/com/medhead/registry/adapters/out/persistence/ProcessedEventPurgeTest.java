package com.medhead.registry.adapters.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.medhead.registry.support.IntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;

@SpringBootTest(properties = {
        "medhead.hospital-registry.fixtures=classpath:fixtures/scenario.json",
        "medhead.hospital-registry.outbox.poll-interval=50ms",
        // Aucun consommateur des demandes : seul BedReservationCycleTest décide celles qu'il publie.
        "spring.kafka.listener.auto-startup=false"})
class ProcessedEventPurgeTest extends IntegrationTest {

    @Autowired
    private ProcessedEventPurge purge;

    @Autowired
    private JdbcClient jdbc;

    @Test
    void onlyRequestsOlderThanTheTopicRetentionAreForgotten() {
        UUID expired = UUID.randomUUID();
        UUID recent = UUID.randomUUID();
        jdbc.sql("INSERT INTO processed_event (event_id, processed_at) VALUES (:id, now() - interval '9 days')")
                .param("id", expired).update();
        jdbc.sql("INSERT INTO processed_event (event_id, processed_at) VALUES (:id, now() - interval '6 days')")
                .param("id", recent).update();

        purge.purge();

        assertThat(jdbc.sql("SELECT event_id FROM processed_event WHERE event_id IN (:ids)")
                .param("ids", java.util.List.of(expired, recent)).query(UUID.class).list()).containsExactly(recent);
    }
}
