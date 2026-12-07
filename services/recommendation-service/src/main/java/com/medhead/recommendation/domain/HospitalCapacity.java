package com.medhead.recommendation.domain;

import java.util.Objects;
import java.util.UUID;

/**
 * Capacité d'un hôpital reçue de {@code medhead.beds.hospital-capacity-changed.v1}.
 *
 * @param hospitalId    identifiant de l'hôpital
 * @param version       version de la capacité, croissante par hôpital
 * @param availableBeds lits disponibles
 */
public record HospitalCapacity(UUID hospitalId, long version, int availableBeds) {

    public HospitalCapacity {
        Objects.requireNonNull(hospitalId, "hospitalId");
        if (availableBeds < 0) {
            throw new IllegalArgumentException("availableBeds must not be negative");
        }
    }
}
