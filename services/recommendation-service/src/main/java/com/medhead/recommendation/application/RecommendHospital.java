package com.medhead.recommendation.application;

import com.medhead.recommendation.domain.GeoPoint;
import com.medhead.recommendation.domain.HospitalRecommender;
import com.medhead.recommendation.domain.LocalHospitalView;
import com.medhead.recommendation.domain.Recommendation;
import java.util.Objects;
import java.util.Optional;

/**
 * Cas d'usage : recommander l'hôpital compétent le plus proche à partir de la copie locale (AD-7, AD-9). Aucun
 * appel synchrone aux données hospitalières ; la demande n'est pas conservée.
 */
public class RecommendHospital {

    private final LocalHospitalView view;

    public RecommendHospital(LocalHospitalView view) {
        this.view = Objects.requireNonNull(view, "view");
    }

    /**
     * Recommande un hôpital.
     *
     * @param specialty code de la spécialité demandée
     * @param emergency position de l'urgence
     * @return la recommandation, vide si aucun hôpital n'offre la spécialité avec un lit disponible
     */
    public Optional<Recommendation> recommend(String specialty, GeoPoint emergency) {
        return HospitalRecommender.recommend(specialty, emergency, view.candidates());
    }
}
