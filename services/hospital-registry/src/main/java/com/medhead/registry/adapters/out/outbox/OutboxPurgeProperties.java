package com.medhead.registry.adapters.out.outbox;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Réglages de la purge de l'outbox.
 *
 * L'intervalle entre deux passages, {@code medhead.hospital-registry.outbox.purge.interval}
 * ({@code MEDHEAD_HOSPITAL_REGISTRY_OUTBOX_PURGE_INTERVAL}), et le délai avant le premier,
 * {@code medhead.hospital-registry.outbox.purge.initial-delay}
 * ({@code MEDHEAD_HOSPITAL_REGISTRY_OUTBOX_PURGE_INITIAL_DELAY}), sont lus directement par {@code @Scheduled} ;
 * ils figurent ici pour documenter leurs valeurs par défaut.
 *
 * @param retention    durée pendant laquelle une ligne relayée est conservée après sa publication
 * @param interval     intervalle entre deux passages
 * @param initialDelay délai avant le premier passage après le démarrage
 * @param batchSize    lignes supprimées au plus par transaction, strictement positif
 */
@ConfigurationProperties("medhead.hospital-registry.outbox.purge")
record OutboxPurgeProperties(@DefaultValue("1h") Duration retention,
                             @DefaultValue("1m") Duration interval,
                             @DefaultValue("1m") Duration initialDelay,
                             @DefaultValue("10000") int batchSize) {

    OutboxPurgeProperties {
        if (batchSize <= 0) {
            throw new IllegalArgumentException(
                    "medhead.hospital-registry.outbox.purge.batch-size must be positive, got " + batchSize);
        }
    }
}
