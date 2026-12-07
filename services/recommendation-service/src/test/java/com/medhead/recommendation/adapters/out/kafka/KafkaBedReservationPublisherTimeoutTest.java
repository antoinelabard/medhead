package com.medhead.recommendation.adapters.out.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.medhead.recommendation.domain.BedReservationRequest;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Accusé absent ou envoi en échec : la publication rend la main dans le délai, compte l'échec et ne journalise pas
 * le contenu de la demande.
 */
@ExtendWith(OutputCaptureExtension.class)
class KafkaBedReservationPublisherTimeoutTest {

    private static final BedReservationRequest REQUEST = new BedReservationRequest(UUID.randomUUID(),
            UUID.randomUUID(), "cardiology", Instant.parse("2026-12-07T10:15:30Z"));

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    @SuppressWarnings("unchecked")
    private KafkaBedReservationPublisher publisher(CompletableFuture<Object> outcome) {
        KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
        when(kafka.send(any(ProducerRecord.class))).thenReturn(outcome);
        return new KafkaBedReservationPublisher(kafka, JsonMapper.builder().build(),
                new ReservationProperties(Duration.ofMillis(50)), meters);
    }

    private double failures() {
        return meters.get(KafkaBedReservationPublisher.FAILURES).tag("service", "recommendation-service")
                .counter().count();
    }

    @Test
    void noAcknowledgementWithinTheTimeoutIsNotRequested(CapturedOutput output) {
        KafkaBedReservationPublisher publisher = publisher(new CompletableFuture<>());
        long start = System.nanoTime();

        boolean requested = publisher.publish(REQUEST);

        assertThat(requested).isFalse();
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofMillis(300));
        assertThat(failures()).isEqualTo(1);
        assertThat(output).contains("not acknowledged").doesNotContain(REQUEST.recommendationId().toString())
                .doesNotContain(REQUEST.hospitalId().toString());
    }

    @Test
    void failedSendIsNotRequested() {
        assertThat(publisher(CompletableFuture.failedFuture(new IllegalStateException("broker down"))).publish(REQUEST))
                .isFalse();
        assertThat(failures()).isEqualTo(1);
    }

    @Test
    void nonPositiveTimeoutIsRejected() {
        org.assertj.core.api.Assertions.assertThatIllegalArgumentException()
                .isThrownBy(() -> new ReservationProperties(Duration.ZERO));
        org.assertj.core.api.Assertions.assertThatIllegalArgumentException()
                .isThrownBy(() -> new ReservationProperties(Duration.ofMillis(-1)));
    }

    @Test
    void acknowledgedSendIsRequestedAndCountsNothing() {
        assertThat(publisher(CompletableFuture.completedFuture(null)).publish(REQUEST)).isTrue();
        assertThat(failures()).isZero();
    }
}
