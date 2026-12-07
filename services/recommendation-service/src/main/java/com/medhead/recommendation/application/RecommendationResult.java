package com.medhead.recommendation.application;

import com.medhead.recommendation.domain.NoHospitalReason;
import com.medhead.recommendation.domain.Recommendation;
import java.util.Objects;

/**
 * Issue d'une demande de recommandation : un hôpital, ou un refus explicite (AD-9).
 */
public sealed interface RecommendationResult {

    /** Un hôpital est recommandé. */
    record Recommended(Recommendation recommendation) implements RecommendationResult {

        public Recommended {
            Objects.requireNonNull(recommendation, "recommendation");
        }
    }

    /** La spécialité n'est pas dans le référentiel NHS ({@code unknown-specialty}). */
    record UnknownSpecialty() implements RecommendationResult {
    }

    /** La position est hors de la zone couverte ({@code location-out-of-area}). */
    record OutOfArea() implements RecommendationResult {
    }

    /** Aucun hôpital convenable ({@code no-hospital-available}), avec son motif. */
    record NoHospitalAvailable(NoHospitalReason reason) implements RecommendationResult {

        public NoHospitalAvailable {
            Objects.requireNonNull(reason, "reason");
        }
    }
}
