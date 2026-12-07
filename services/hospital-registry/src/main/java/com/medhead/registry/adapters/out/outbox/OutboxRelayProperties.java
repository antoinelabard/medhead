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
 * @param batchSize   lignes publiées au plus par cycle
 * @param sendTimeout attente maximale de l'accusé de Kafka par ligne, une fois l'envoi accepté par le producteur
 *                    (l'attente avant acceptation est bornée par {@code max.block.ms})
 */
@ConfigurationProperties("medhead.hospital-registry.outbox")
record OutboxRelayProperties(@DefaultValue("100") int batchSize,
                             @DefaultValue("5s") Duration sendTimeout) {
}
