package com.medhead.recommendation.application;

import com.medhead.recommendation.application.port.TravelDistancePort;
import com.medhead.recommendation.application.port.TravelDistanceUnavailableException;
import com.medhead.recommendation.domain.CandidateHospital;
import com.medhead.recommendation.domain.GeoPoint;
import com.medhead.recommendation.domain.HospitalRecommender;
import com.medhead.recommendation.domain.LocalHospitalView;
import com.medhead.recommendation.domain.Recommendation;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Cas d'usage : recommander l'hôpital compétent le plus proche par la route (AD-7, AD-8, AD-9). Les candidats
 * viennent de la copie locale ; seuls les {@code k} plus proches à vol d'oiseau sont soumis au calcul routier. Si les
 * distances routières manquent, la recommandation se replie sur le vol d'oiseau et est marquée dégradée. La demande
 * n'est pas conservée.
 */
public class RecommendHospital {

    private final LocalHospitalView view;
    private final TravelDistancePort travelDistance;
    private final Settings settings;

    public RecommendHospital(LocalHospitalView view, TravelDistancePort travelDistance, Settings settings) {
        this.view = Objects.requireNonNull(view, "view");
        this.travelDistance = Objects.requireNonNull(travelDistance, "travelDistance");
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * Recommande un hôpital.
     *
     * @param specialty code de la spécialité demandée
     * @param emergency position de l'urgence
     * @return la recommandation, vide si aucun hôpital n'offre la spécialité avec un lit disponible
     */
    public Optional<Recommendation> recommend(String specialty, GeoPoint emergency) {
        List<CandidateHospital> shortlist = HospitalRecommender.shortlist(specialty, emergency, view.candidates(),
                settings.candidates());
        if (shortlist.isEmpty()) {
            return Optional.empty();
        }
        try {
            List<OptionalDouble> distances = travelDistance.distancesMeters(emergency,
                    shortlist.stream().map(CandidateHospital::location).toList());
            Optional<Recommendation> byRoad = HospitalRecommender.byRoad(shortlist, distances);
            if (byRoad.isPresent()) {
                return byRoad;
            }
        } catch (TravelDistanceUnavailableException e) {
            // Repli à vol d'oiseau ci-dessous ; l'adaptateur a déjà signalé l'échec.
        }
        return HospitalRecommender.byCrowFlight(emergency, shortlist, settings.detourFactor());
    }

    /**
     * Réglages de la recommandation.
     *
     * @param candidates   nombre de candidats soumis au calcul routier ({@code k}), de 1 à {@link #MAX_CANDIDATES}
     * @param detourFactor coefficient appliqué à la distance à vol d'oiseau en repli, au moins 1
     */
    public record Settings(int candidates, double detourFactor) {

        /**
         * Plafond de {@code k} : la requête OSRM porte {@code k + 1} points et {@code routing-service} refuse les
         * tables de plus de 100 points ({@code --max-table-size 100}).
         */
        public static final int MAX_CANDIDATES = 99;

        public Settings {
            if (candidates < 1 || candidates > MAX_CANDIDATES) {
                throw new IllegalArgumentException("candidates must be between 1 and " + MAX_CANDIDATES);
            }
            if (!(detourFactor >= 1)) {
                throw new IllegalArgumentException("detourFactor must be at least 1");
            }
        }
    }
}
