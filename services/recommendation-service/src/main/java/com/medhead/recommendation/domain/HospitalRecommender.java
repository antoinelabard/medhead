package com.medhead.recommendation.domain;

import java.text.Collator;
import java.util.Collection;
import java.util.Comparator;
import java.util.Locale;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Règles de décision (AD-8, AD-9). Seuls les hôpitaux qui offrent la spécialité et ont au moins un lit disponible
 * sont candidats ; les {@code k} plus proches à vol d'oiseau sont départagés par la distance routière. Sans distance
 * routière exploitable, le plus proche à vol d'oiseau est retenu, sa distance multipliée par un coefficient de
 * détour, et la recommandation est dégradée. À distance égale (au mètre près), l'hôpital ayant le plus de lits
 * disponibles l'emporte, puis le nom dans l'ordre alphabétique français, puis l'identifiant.
 */
public final class HospitalRecommender {

    /** Ordre alphabétique français : accents et casse ne départagent qu'en dernier recours. */
    private static final Comparator<Object> FRENCH = Collator.getInstance(Locale.FRENCH);

    /** Ordre de préférence entre recommandations : distance, puis lits, puis nom, puis identifiant. */
    static final Comparator<Recommendation> PREFERENCE = Comparator
            .comparingLong(Recommendation::distanceMeters)
            .thenComparing(r -> r.hospital().availableBeds(), Comparator.reverseOrder())
            .thenComparing(r -> r.hospital().name(), FRENCH)
            .thenComparing(r -> r.hospital().hospitalId());

    private HospitalRecommender() {
    }

    /**
     * Présélection : les candidats éligibles les plus proches à vol d'oiseau. À distance égale au mètre près, le même
     * départage que la décision (lits, nom, identifiant) choisit qui entre dans les {@code k} : le résultat ne dépend
     * jamais de l'ordre de la copie locale.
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
                .map(h -> new Recommendation(h, Math.round(emergency.distanceMetersTo(h.location())), true))
                .sorted(PREFERENCE)
                .limit(limit)
                .map(Recommendation::hospital)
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
            Recommendation candidate = new Recommendation(shortlist.get(i), Math.round(distance.getAsDouble()), false);
            if (best == null || PREFERENCE.compare(candidate, best) < 0) {
                best = candidate;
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
                .map(h -> new Recommendation(h, Math.round(emergency.distanceMetersTo(h.location()) * detourFactor),
                        true))
                .min(PREFERENCE);
    }

    /**
     * Motif de l'absence d'hôpital convenable, calculé sur tous les hôpitaux candidats de la copie locale. Un
     * hôpital dont la capacité n'a pas encore été reçue n'est pas candidat et n'entre pas dans le motif ; une fois la
     * copie rattrapée (readiness, AD-7), ce cas ne se présente que pour un hôpital dont le registre n'a publié que le
     * profil.
     *
     * @param specialty  code de la spécialité demandée
     * @param candidates hôpitaux connus
     * @return {@link NoHospitalReason#NO_BED_AVAILABLE} si un hôpital offre la spécialité, sinon
     *         {@link NoHospitalReason#SPECIALTY_NOT_OFFERED}
     */
    public static NoHospitalReason noHospitalReason(String specialty, Collection<CandidateHospital> candidates) {
        return candidates.stream().anyMatch(h -> h.specialties().contains(specialty))
                ? NoHospitalReason.NO_BED_AVAILABLE : NoHospitalReason.SPECIALTY_NOT_OFFERED;
    }
}
