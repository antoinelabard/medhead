package com.medhead.registry.domain;

import java.util.Objects;
import java.util.Optional;

/**
 * Lits d'un hôpital, avec la version de capacité publiée qui sert de verrou optimiste (AD-4, AD-5).
 *
 * @param hospitalId      hôpital
 * @param availableBeds   lits disponibles, jamais négatifs
 * @param initialBeds     capacité du dernier import, remise par le réapprovisionnement (AD-18)
 * @param capacityVersion version de la dernière capacité publiée
 */
public record BedStock(HospitalId hospitalId, int availableBeds, int initialBeds, long capacityVersion) {

    public BedStock {
        Objects.requireNonNull(hospitalId, "hospitalId");
        if (availableBeds < 0 || initialBeds < 0) {
            throw new IllegalArgumentException("Bed counts cannot be negative for hospital " + hospitalId);
        }
        if (capacityVersion < 1) {
            throw new IllegalArgumentException("Capacity versions start at 1 for hospital " + hospitalId);
        }
    }

    /**
     * Réserve un lit : un lit de moins, nouvelle version de capacité.
     *
     * @return le stock après réservation, vide s'il ne reste aucun lit
     */
    public Optional<BedStock> reserve() {
        if (availableBeds == 0) {
            return Optional.empty();
        }
        return Optional.of(new BedStock(hospitalId, availableBeds - 1, initialBeds, capacityVersion + 1));
    }

    /** Remet la capacité initiale, dans une nouvelle version de capacité. */
    public BedStock replenished() {
        return new BedStock(hospitalId, initialBeds, initialBeds, capacityVersion + 1);
    }

    /** État de capacité complet à publier pour ce stock. */
    public HospitalCapacityChanged capacityChanged() {
        return new HospitalCapacityChanged(hospitalId, capacityVersion, availableBeds);
    }
}
