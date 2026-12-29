package com.medhead.recommendation.adapters.out.kafka;

import com.medhead.recommendation.warmup.WarmUp;
import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Préchauffe le chemin d'envoi du producteur des demandes de réservation (AD-5) avant que l'instance se déclare
 * prête : métadonnées du topic des demandes, puis un envoi accusé sur le topic dédié
 * {@value #TOPIC} (lu par personne, rétention courte), qui établit la connexion au leader et l'identifiant du
 * producteur idempotent. Aucun message sur le topic des demandes. Le délai d'accusé de 50 ms et {@code max.block.ms}
 * restent inchangés pour les demandes ; seule la tentative de préchauffage est bornée à {@link #ATTEMPT}. En échec,
 * nouvelle tentative en tâche de fond ({@link WarmUp}) ; l'avertissement ne cite que le type d'exception.
 */
@Component
class KafkaWarmUp extends WarmUp {

    static final String TOPIC = "medhead.recommendation-service.warm-up.v1";
    /** Durée maximale d'une tentative, métadonnées et accusé compris. */
    static final Duration ATTEMPT = Duration.ofSeconds(5);
    private static final long METADATA_PAUSE_MILLIS = 100;

    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    @Autowired
    KafkaWarmUp(KafkaTemplate<String, String> kafka, JsonMapper jsonMapper) {
        this(kafka, jsonMapper, Clock.systemUTC(), RETRY_DELAY);
    }

    KafkaWarmUp(KafkaTemplate<String, String> kafka, JsonMapper jsonMapper, Clock clock, Duration retryDelay) {
        super("Kafka", retryDelay);
        this.kafka = kafka;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    @Override
    protected void attempt() throws InterruptedException {
        long deadline = System.nanoTime() + ATTEMPT.toNanos();
        metadata(KafkaBedReservationPublisher.TOPIC, deadline);
        metadata(TOPIC, deadline);
        try {
            kafka.send(record()).get(Math.max(deadline - System.nanoTime(), 0), TimeUnit.NANOSECONDS);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            throw new Failure("warm-up send failed (" + cause.getClass().getSimpleName() + ")");
        } catch (TimeoutException e) {
            throw new Failure("warm-up send not acknowledged (TimeoutException)");
        }
    }

    /**
     * Charge les métadonnées d'un topic : chaque appel est borné par {@code max.block.ms} (le délai de publication) ;
     * le producteur poursuit la récupération entre deux appels.
     */
    private void metadata(String topic, long deadline) throws InterruptedException {
        while (true) {
            if (stopping()) {
                throw new InterruptedException("warm-up stopped");
            }
            try {
                kafka.partitionsFor(topic);
                return;
            } catch (RuntimeException e) {
                if (System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(METADATA_PAUSE_MILLIS) >= deadline) {
                    throw new Failure("topic metadata not loaded (" + e.getClass().getSimpleName() + ")");
                }
                Thread.sleep(METADATA_PAUSE_MILLIS);
            }
        }
    }

    private ProducerRecord<String, String> record() {
        String now = KafkaBedReservationPublisher.utc(clock.instant());
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("sentAt", now);
        ProducerRecord<String, String> record = new ProducerRecord<>(TOPIC, null, jsonMapper.writeValueAsString(payload));
        KafkaBedReservationPublisher.header(record, "ce_specversion", "1.0");
        KafkaBedReservationPublisher.header(record, "ce_id", UUID.randomUUID().toString());
        KafkaBedReservationPublisher.header(record, "ce_source", KafkaBedReservationPublisher.SOURCE);
        KafkaBedReservationPublisher.header(record, "ce_type", TOPIC);
        KafkaBedReservationPublisher.header(record, "ce_time", now);
        KafkaBedReservationPublisher.header(record, "content-type", "application/json");
        return record;
    }
}
