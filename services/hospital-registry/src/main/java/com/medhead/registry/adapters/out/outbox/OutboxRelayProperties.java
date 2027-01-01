package com.medhead.registry.adapters.out.outbox;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Réglages du relais de l'outbox.
 *
 * L'intervalle entre deux cycles, {@code medhead.hospital-registry.outbox.poll-interval}
 * ({@code MEDHEAD_HOSPITAL_REGISTRY_OUTBOX_POLL_INTERVAL}), est lu directement par {@code @Scheduled}.
 *
 * @param batchSize   lignes envoyées au plus par lot, de 1 à {@value #MAX_BATCH_SIZE}
 *                    ({@code MEDHEAD_HOSPITAL_REGISTRY_OUTBOX_BATCH_SIZE})
 * @param sendTimeout attente maximale de l'ensemble des accusés d'un lot, une fois ses envois acceptés par le
 *                    producteur (l'attente avant acceptation est bornée par {@code max.block.ms}), strictement
 *                    positive ({@code MEDHEAD_HOSPITAL_REGISTRY_OUTBOX_SEND_TIMEOUT})
 */
@ConfigurationProperties("medhead.hospital-registry.outbox")
record OutboxRelayProperties(@DefaultValue("1000") int batchSize,
                             @DefaultValue("5s") Duration sendTimeout) {

    /** Borne de la taille de lot : les séquences accusées d'un lot sont marquées en une instruction. */
    static final int MAX_BATCH_SIZE = 10_000;

    OutboxRelayProperties {
        if (batchSize <= 0 || batchSize > MAX_BATCH_SIZE) {
            throw new IllegalArgumentException("medhead.hospital-registry.outbox.batch-size must be between 1 and "
                    + MAX_BATCH_SIZE + ", got " + batchSize);
        }
        if (sendTimeout == null || sendTimeout.isNegative() || sendTimeout.isZero()) {
            throw new IllegalArgumentException(
                    "medhead.hospital-registry.outbox.send-timeout must be positive, got " + sendTimeout);
        }
    }
}
