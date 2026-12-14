package com.medhead.recommendation.application;

import com.medhead.recommendation.application.port.BedReservationPublisher;
import com.medhead.recommendation.application.port.SpecialtyCatalog;
import com.medhead.recommendation.application.port.TravelDistancePort;
import com.medhead.recommendation.application.port.TravelDistanceUnavailableException;
import com.medhead.recommendation.domain.BedReservationRequest;
import com.medhead.recommendation.domain.CandidateHospital;
import com.medhead.recommendation.domain.GeoPoint;
import com.medhead.recommendation.domain.HospitalRecommender;
import com.medhead.recommendation.domain.LocalHospitalView;
import com.medhead.recommendation.domain.Recommendation;
import com.medhead.recommendation.domain.ServiceArea;
import com.medhead.recommendation.domain.Specialty;
import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Cas d'usage : recommander l'hôpital compétent le plus proche par la route (AD-7, AD-8, AD-9). Les candidats
 * viennent de la copie locale ; seuls les {@code k} plus proches à vol d'oiseau sont soumis au calcul routier. Si les
 * distances routières manquent, la recommandation se replie sur le vol d'oiseau et est marquée dégradée. Avant toute
 * recherche, la spécialité doit appartenir au référentiel NHS et la position à la zone couverte. Chaque
 * recommandation publie une demande de réservation de lit ; un refus n'en publie aucune (AD-5). La demande n'est pas
 * conservée.
 */
public class RecommendHospital {

    private final LocalHospitalView view;
    private final TravelDistancePort travelDistance;
    private final Set<String> knownSpecialties;
    private final ServiceArea serviceArea;
    private final BedReservationPublisher reservations;
    private final Clock clock;
    private final Settings settings;

    public RecommendHospital(LocalHospitalView view, TravelDistancePort travelDistance, SpecialtyCatalog specialties,
                             ServiceArea serviceArea, BedReservationPublisher reservations, Clock clock,
                             Settings settings) {
        this.view = Objects.requireNonNull(view, "view");
        this.travelDistance = Objects.requireNonNull(travelDistance, "travelDistance");
        this.knownSpecialties = specialties.findAll().stream().map(Specialty::code).collect(Collectors.toUnmodifiableSet());
        this.serviceArea = Objects.requireNonNull(serviceArea, "serviceArea");
        this.reservations = Objects.requireNonNull(reservations, "reservations");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * Recommande un hôpital.
     *
     * @param specialty code de la spécialité demandée
     * @param emergency position de l'urgence
     * @return l'hôpital recommandé, ou le refus : spécialité inconnue, hors zone, ou aucun hôpital avec son motif
     */
    public RecommendationResult recommend(String specialty, GeoPoint emergency) {
        if (!knownSpecialties.contains(specialty)) {
            return new RecommendationResult.UnknownSpecialty();
        }
        if (!serviceArea.contains(emergency)) {
            return new RecommendationResult.OutOfArea();
        }
        List<CandidateHospital> candidates = view.candidates();
        List<CandidateHospital> shortlist = HospitalRecommender.shortlist(specialty, emergency, candidates,
                settings.candidates());
        if (shortlist.isEmpty()) {
            return new RecommendationResult.NoHospitalAvailable(
                    HospitalRecommender.noHospitalReason(specialty, candidates));
        }
        Recommendation recommendation = byRoadOrCrowFlight(emergency, shortlist);
        UUID recommendationId = UUID.randomUUID();
        boolean requested = publish(new BedReservationRequest(recommendationId,
                recommendation.hospital().hospitalId(), specialty, clock.instant()));
        return new RecommendationResult.Recommended(recommendation, recommendationId, requested);
    }

    /** Une publication qui échoue ne fait jamais perdre la recommandation (AD-5) : elle est « non demandée ». */
    private boolean publish(BedReservationRequest request) {
        try {
            return reservations.publish(request);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private Recommendation byRoadOrCrowFlight(GeoPoint emergency, List<CandidateHospital> shortlist) {
        try {
            List<OptionalDouble> distances = travelDistance.distancesMeters(emergency,
                    shortlist.stream().map(CandidateHospital::location).toList());
            Optional<Recommendation> byRoad = HospitalRecommender.byRoad(shortlist, distances);
            if (byRoad.isPresent()) {
                return byRoad.get();
            }
        } catch (TravelDistanceUnavailableException e) {
            // Repli à vol d'oiseau ci-dessous ; l'adaptateur a déjà signalé l'échec.
        }
        return HospitalRecommender.byCrowFlight(emergency, shortlist, settings.detourFactor()).orElseThrow();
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
