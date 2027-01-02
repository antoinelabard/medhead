package com.medhead.registry.adapters.in.kafka;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Réglages du consommateur des demandes de réservation.
 *
 * @param concurrency consommateurs du groupe {@code hospital-registry} dans cette instance, de 1 à
 *                    {@value #MAX_CONCURRENCY} ({@code MEDHEAD_HOSPITAL_REGISTRY_RESERVATIONS_CONCURRENCY}) : chacun
 *                    lit ses partitions dans l'ordre, une demande à la fois, donc les demandes d'un même hôpital
 *                    (même clé, même partition) restent décidées dans leur ordre d'arrivée
 */
@ConfigurationProperties("medhead.hospital-registry.reservations")
record ReservationConsumerProperties(@DefaultValue("6") int concurrency) {

    /**
     * Partitions du topic des demandes ({@code infra/kafka/topics.yaml}, AD-3) : un consommateur de plus n'aurait
     * aucune partition à lire.
     */
    static final int MAX_CONCURRENCY = 6;

    ReservationConsumerProperties {
        if (concurrency <= 0 || concurrency > MAX_CONCURRENCY) {
            throw new IllegalArgumentException("medhead.hospital-registry.reservations.concurrency must be between 1 "
                    + "and " + MAX_CONCURRENCY + ", got " + concurrency);
        }
    }
}
