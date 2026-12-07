package com.medhead.recommendation.domain;

import java.util.Collection;
import java.util.Comparator;
import java.util.Objects;
import java.util.Optional;

/**
 * Règle de décision (AD-9) : parmi les hôpitaux qui offrent la spécialité et ont au moins un lit disponible, le plus
 * proche. Sans distance routière, la distance est à vol d'oiseau et la recommandation est dégradée (AD-8).
 */
public final class HospitalRecommender {

    private HospitalRecommender() {
    }

    /**
     * Choisit l'hôpital à recommander.
     *
     * @param specialty  code de la spécialité demandée
     * @param emergency  position de l'urgence
     * @param candidates hôpitaux connus
     * @return la recommandation, vide si aucun hôpital ne convient
     */
    public static Optional<Recommendation> recommend(String specialty, GeoPoint emergency,
                                                     Collection<CandidateHospital> candidates) {
        Objects.requireNonNull(specialty, "specialty");
        Objects.requireNonNull(emergency, "emergency");
        return candidates.stream()
                .filter(h -> h.availableBeds() > 0 && h.specialties().contains(specialty))
                .map(h -> new Recommendation(h, Math.round(emergency.distanceMetersTo(h.location())), true))
                .min(Comparator.comparingLong(Recommendation::distanceMeters));
    }
}
