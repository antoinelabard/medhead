package com.medhead.recommendation.domain;

import java.util.Objects;

/**
 * Hôpital recommandé.
 *
 * @param hospital       hôpital retenu
 * @param distanceMeters distance à l'urgence, en mètres
 * @param degraded       vrai quand la distance est à vol d'oiseau et non routière (AD-8)
 */
public record Recommendation(CandidateHospital hospital, long distanceMeters, boolean degraded) {

    public Recommendation {
        Objects.requireNonNull(hospital, "hospital");
    }
}
