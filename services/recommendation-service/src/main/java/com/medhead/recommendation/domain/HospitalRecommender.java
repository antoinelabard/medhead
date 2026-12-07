package com.medhead.recommendation.domain;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Règles de décision (AD-8, AD-9). Seuls les hôpitaux qui offrent la spécialité et ont au moins un lit disponible
 * sont candidats ; les {@code k} plus proches à vol d'oiseau sont départagés par la distance routière. Sans distance
 * routière exploitable, le plus proche à vol d'oiseau est retenu, sa distance multipliée par un coefficient de
 * détour, et la recommandation est dégradée.
 */
public final class HospitalRecommender {

    private HospitalRecommender() {
    }

    /**
     * Présélection : les candidats éligibles les plus proches à vol d'oiseau.
     *
     * @param specialty  code de la spécialité demandée
     * @param emergency  position de l'urgence
     * @param candidates hôpitaux connus
     * @param limit      nombre maximal de candidats gardés, au moins 1
     * @return candidats éligibles, du plus proche au plus lointain à vol d'oiseau
     */
    public static List<CandidateHospital> shortlist(String specialty, GeoPoint emergency,
                                                    Collection<CandidateHospital> candidates, int limit) {
        Objects.requireNonNull(specialty, "specialty");
        Objects.requireNonNull(emergency, "emergency");
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be at least 1");
        }
        return candidates.stream()
                .filter(h -> h.availableBeds() > 0 && h.specialties().contains(specialty))
                .sorted(Comparator.comparingDouble(h -> emergency.distanceMetersTo(h.location())))
                .limit(limit)
                .toList();
    }

    /**
     * Décision par la route : le candidat à la plus courte distance routière ; une distance absente (OSRM renvoie
     * {@code null} pour une destination injoignable) exclut le candidat. Une distance de 0 m est valide : l'urgence
     * est à l'hôpital.
     *
     * @param shortlist     candidats présélectionnés
     * @param roadDistances distance routière en mètres de chaque candidat, dans le même ordre
     * @return la recommandation, vide si aucune distance n'est exploitable
     */
    public static Optional<Recommendation> byRoad(List<CandidateHospital> shortlist, List<OptionalDouble> roadDistances) {
        if (shortlist.size() != roadDistances.size()) {
            throw new IllegalArgumentException("One road distance per candidate is required");
        }
        Recommendation best = null;
        for (int i = 0; i < shortlist.size(); i++) {
            OptionalDouble distance = roadDistances.get(i);
            if (distance.isEmpty() || !(distance.getAsDouble() >= 0)) {
                continue;
            }
            long meters = Math.round(distance.getAsDouble());
            if (best == null || meters < best.distanceMeters()) {
                best = new Recommendation(shortlist.get(i), meters, false);
            }
        }
        return Optional.ofNullable(best);
    }

    /**
     * Repli à vol d'oiseau (AD-8) : le candidat le plus proche, distance multipliée par le coefficient de détour.
     *
     * @param emergency    position de l'urgence
     * @param shortlist    candidats présélectionnés
     * @param detourFactor coefficient appliqué à la distance à vol d'oiseau, au moins 1
     * @return la recommandation dégradée, vide sans candidat
     */
    public static Optional<Recommendation> byCrowFlight(GeoPoint emergency, List<CandidateHospital> shortlist,
                                                        double detourFactor) {
        if (!(detourFactor >= 1)) {
            throw new IllegalArgumentException("detourFactor must be at least 1");
        }
        return shortlist.stream()
                .min(Comparator.comparingDouble(h -> emergency.distanceMetersTo(h.location())))
                .map(h -> new Recommendation(h, Math.round(emergency.distanceMetersTo(h.location()) * detourFactor),
                        true));
    }
}
