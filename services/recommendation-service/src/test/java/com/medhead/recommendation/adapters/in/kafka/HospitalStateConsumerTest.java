package com.medhead.recommendation.adapters.in.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.medhead.recommendation.domain.CandidateHospital;
import com.medhead.recommendation.domain.LocalHospitalView;
import com.medhead.recommendation.support.IntegrationTest;
import com.medhead.recommendation.support.StateEventPublisher;
import com.medhead.recommendation.application.UpdateLocalView;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.json.JsonMapper;

/**
 * Copie locale alimentée par un Kafka réel : rattrapage, versions en retard, tombstones, messages illisibles.
 * Chaque test utilise ses propres hôpitaux, placés loin de Londres et sans spécialité des scénarios, pour ne rien
 * changer aux recommandations des autres tests qui partagent le Kafka.
 */
@SpringBootTest
class HospitalStateConsumerTest extends IntegrationTest {

    @Autowired
    private LocalHospitalView view;

    @Autowired
    private HospitalStateConsumer consumer;

    @Autowired
    private KafkaProperties kafkaProperties;

    private final StateEventPublisher publisher = new StateEventPublisher(KAFKA.getBootstrapServers());

    @AfterEach
    void closePublisher() {
        publisher.close();
    }

    private Optional<CandidateHospital> candidate(UUID id) {
        return view.candidates().stream().filter(c -> c.hospitalId().equals(id)).findFirst();
    }

    @Test
    void catchesUpAndAppliesNewStates() {
        UUID id = UUID.randomUUID();

        publisher.profile(id, 10, "Hôpital A", -20.0, 20.0, List.of("tropical-medicine"));
        publisher.capacity(id, 10, 3);

        await().atMost(Duration.ofSeconds(20)).until(() -> consumer.isCaughtUp() && candidate(id).isPresent());
        assertThat(candidate(id)).hasValueSatisfying(c -> assertThat(c.availableBeds()).isEqualTo(3));
    }

    @Test
    void ignoresALateVersionAndKeepsConsumingAfterAnUnreadableRecord() {
        UUID id = UUID.randomUUID();
        publisher.profile(id, 5, "Hôpital B", -20.0, 20.0, List.of("tropical-medicine"));
        publisher.capacity(id, 5, 4);
        await().atMost(Duration.ofSeconds(20)).until(() -> candidate(id).isPresent());

        // Même partition (même clé) : quand v6 est appliquée, v4 et le message illisible ont été lus avant.
        publisher.capacity(id, 4, 0);
        publisher.raw(StateEventPublisher.CAPACITY, id.toString(), "{not json", StateEventPublisher.CAPACITY);
        publisher.capacity(id, 6, 1);
        await().atMost(Duration.ofSeconds(20)).until(() -> candidate(id).map(c -> c.availableBeds() == 1).orElse(false));

        // v4 ignorée : elle aurait mis la capacité à 0 ; la rejouer après v6 ne change toujours rien.
        publisher.capacity(id, 4, 0);
        UUID marker = UUID.randomUUID();
        publisher.raw(StateEventPublisher.CAPACITY, id.toString(), null, "not-the-topic");
        publisher.profile(marker, 1, "Marqueur", -20.0, 20.0, List.of("tropical-medicine"));
        publisher.capacity(marker, 1, 1);
        await().atMost(Duration.ofSeconds(20)).until(() -> candidate(marker).isPresent());
        await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(3))
                .until(() -> candidate(id).map(c -> c.availableBeds() == 1).orElse(false));
    }

    @Test
    void tombstoneRemovesTheHospital() {
        UUID id = UUID.randomUUID();
        publisher.profile(id, 1, "Hôpital C", -20.0, 20.0, List.of("tropical-medicine"));
        publisher.capacity(id, 1, 2);
        await().atMost(Duration.ofSeconds(20)).until(() -> candidate(id).isPresent());

        publisher.raw(StateEventPublisher.PROFILE, id.toString(), null, StateEventPublisher.PROFILE);

        await().atMost(Duration.ofSeconds(20)).until(() -> candidate(id).isEmpty());
    }

    @Test
    void isNotReadyBeforeEveryRecordPresentAtStartupIsApplied() throws InterruptedException {
        // Des états déjà dans Kafka avant le démarrage d'une nouvelle instance de la copie.
        List<UUID> existing = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        for (UUID id : existing) {
            publisher.profile(id, 1, "Existant", -20.0, 20.0, List.of("tropical-medicine"));
            publisher.capacity(id, 1, 2);
        }
        LocalHospitalView freshView = new LocalHospitalView();
        HospitalStateConsumer fresh = new HospitalStateConsumer(kafkaProperties, new UpdateLocalView(freshView),
                JsonMapper.builder().build());
        assertThat(fresh.isCaughtUp()).isFalse();

        fresh.start();
        try {
            await().atMost(Duration.ofSeconds(20)).until(fresh::isCaughtUp);
            // Dès qu'elle se dit prête, la copie contient tout ce qui existait au démarrage.
            assertThat(freshView.candidates()).extracting(CandidateHospital::hospitalId).containsAll(existing);
        } finally {
            fresh.stop();
        }
    }
}
