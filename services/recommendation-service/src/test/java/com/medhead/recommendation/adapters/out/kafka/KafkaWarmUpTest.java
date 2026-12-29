package com.medhead.recommendation.adapters.out.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.medhead.recommendation.support.Contracts;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.errors.TimeoutException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Préchauffage du chemin d'envoi Kafka contre un faux {@code KafkaTemplate} : un envoi accusé sur le topic dédié,
 * jamais sur celui des demandes ; réessai en tâche de fond après un échec, avertissement réduit au type d'exception.
 */
@ExtendWith(OutputCaptureExtension.class)
class KafkaWarmUpTest {

    @SuppressWarnings("unchecked")
    private final KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
    private final KafkaWarmUp warmUp = new KafkaWarmUp(kafka, JsonMapper.builder().build(),
            Clock.fixed(Instant.parse("2026-12-23T08:00:00Z"), ZoneOffset.UTC), Duration.ofMillis(200));

    @AfterEach
    void stop() throws InterruptedException {
        warmUp.destroy();
    }

    @Test
    @SuppressWarnings("unchecked")
    void oneAcknowledgedSendOnTheWarmUpTopicAndNothingOnTheRequestsTopic() {
        when(kafka.send(any(ProducerRecord.class))).thenReturn(CompletableFuture.completedFuture(null));

        warmUp.start();
        await().atMost(Duration.ofSeconds(5)).until(warmUp::isWarm);

        verify(kafka).partitionsFor(KafkaBedReservationPublisher.TOPIC);
        verify(kafka).partitionsFor(KafkaWarmUp.TOPIC);
        ArgumentCaptor<ProducerRecord<String, String>> sent = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafka, times(1)).send(sent.capture());
        ProducerRecord<String, String> record = sent.getValue();
        assertThat(record.topic()).isEqualTo("medhead.recommendation-service.warm-up.v1");
        assertThat(record.key()).isNull();
        assertThat(header(record, "ce_type")).isEqualTo(KafkaWarmUp.TOPIC);
        assertThat(header(record, "ce_source")).isEqualTo("/services/recommendation-service");
        assertThat(header(record, "ce_specversion")).isEqualTo("1.0");
        assertThat(UUID.fromString(header(record, "ce_id"))).isNotNull();
        var payload = JsonMapper.builder().build().readTree(record.value());
        assertThat(Contracts.eventSchema("recommendation-service-warm-up.v1").validate(payload)).isEmpty();
        assertThat(payload.get("sentAt").asString()).isEqualTo("2026-12-23T08:00:00Z");
    }

    @Test
    @SuppressWarnings("unchecked")
    void aFailedSendIsRetriedInTheBackgroundAndLoggedWithItsTypeOnly(CapturedOutput output) {
        when(kafka.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.failedFuture(new TimeoutException("broker kafka:9092 secret detail")))
                .thenReturn(CompletableFuture.completedFuture(null));

        warmUp.start();
        await().atMost(Duration.ofSeconds(5)).until(warmUp::isWarm);

        verify(kafka, times(2)).send(any(ProducerRecord.class));
        assertThat(output).contains("Kafka not warmed up").contains("TimeoutException")
                .doesNotContain("secret detail");
    }

    @Test
    @SuppressWarnings("unchecked")
    void missingMetadataIsRetriedWithinTheAttempt() {
        when(kafka.partitionsFor(anyString())).thenThrow(new TimeoutException("no metadata"))
                .thenThrow(new TimeoutException("no metadata")).thenReturn(List.of());
        when(kafka.send(any(ProducerRecord.class))).thenReturn(CompletableFuture.completedFuture(null));

        warmUp.start();
        await().atMost(Duration.ofSeconds(5)).until(warmUp::isWarm);

        verify(kafka, atLeast(3)).partitionsFor(anyString());
        verify(kafka, times(1)).send(any(ProducerRecord.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void notWarmAndNoSendWhileTheBrokerIsUnreachable() {
        when(kafka.partitionsFor(anyString())).thenThrow(new TimeoutException("no metadata"));

        warmUp.start();

        await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(2)).until(() -> !warmUp.isWarm());
        verify(kafka, never()).send(any(ProducerRecord.class));
    }

    private static String header(ProducerRecord<String, String> record, String name) {
        var header = record.headers().lastHeader(name);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }
}
