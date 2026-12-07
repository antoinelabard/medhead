package com.medhead.recommendation.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.List;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Le tableau des exigences §Scénario, avec les positions de {@code contracts/fixtures/scenario.json}.
 */
class HospitalRecommenderTest {

    private static final CandidateHospital FRED_BROOKS = new CandidateHospital(UUID.randomUUID(),
            "Hôpital Fred Brooks", new GeoPoint(51.4980, -0.1186), Set.of("cardiology", "immunology"), 2);
    private static final CandidateHospital JULIA_CRUSHER = new CandidateHospital(UUID.randomUUID(),
            "Hôpital Julia Crusher", new GeoPoint(51.5246, -0.1340), Set.of("cardiology"), 0);
    private static final CandidateHospital BEVERLY_BASHIR = new CandidateHospital(UUID.randomUUID(),
            "Hôpital Beverly Bashir", new GeoPoint(51.4685, -0.0937),
            Set.of("immunology", "diagnostic-neuropathology"), 5);
    private static final List<CandidateHospital> SCENARIO = List.of(FRED_BROOKS, JULIA_CRUSHER, BEVERLY_BASHIR);
    private static final GeoPoint NEAR_FRED_BROOKS = new GeoPoint(51.499, -0.119);

    @Test
    void shortlistKeepsEligibleHospitalsClosestFirst() {
        GeoPoint nearBeverlyBashir = new GeoPoint(51.4690, -0.0940);

        assertThat(HospitalRecommender.shortlist("immunology", nearBeverlyBashir, SCENARIO, 5))
                .containsExactly(BEVERLY_BASHIR, FRED_BROOKS);
        assertThat(HospitalRecommender.shortlist("cardiology", NEAR_FRED_BROOKS, SCENARIO, 5))
                .as("Julia Crusher n'a pas de lit").containsExactly(FRED_BROOKS);
        assertThat(HospitalRecommender.shortlist("vascular-surgery", NEAR_FRED_BROOKS, SCENARIO, 5)).isEmpty();
    }

    @Test
    void shortlistKeepsAtMostTheKClosest() {
        assertThat(HospitalRecommender.shortlist("immunology", NEAR_FRED_BROOKS, SCENARIO, 1))
                .containsExactly(FRED_BROOKS);
        assertThatIllegalArgumentException()
                .isThrownBy(() -> HospitalRecommender.shortlist("immunology", NEAR_FRED_BROOKS, SCENARIO, 0));
    }

    @Test
    void roadDistanceDecidesEvenAgainstCrowFlight() {
        List<CandidateHospital> shortlist = List.of(FRED_BROOKS, BEVERLY_BASHIR);

        Recommendation recommendation = HospitalRecommender.byRoad(shortlist,
                List.of(OptionalDouble.of(9_000.4), OptionalDouble.of(6_000.6))).orElseThrow();

        assertThat(recommendation.hospital()).isEqualTo(BEVERLY_BASHIR);
        assertThat(recommendation.distanceMeters()).isEqualTo(6_001);
        assertThat(recommendation.degraded()).isFalse();
    }

    @Test
    void unreachableDistanceExcludesTheCandidateButZeroIsTheBestDistance() {
        List<CandidateHospital> shortlist = List.of(FRED_BROOKS, BEVERLY_BASHIR);

        assertThat(HospitalRecommender.byRoad(shortlist, List.of(OptionalDouble.empty(), OptionalDouble.of(7_000))))
                .hasValueSatisfying(r -> assertThat(r.hospital()).isEqualTo(BEVERLY_BASHIR));
        // Urgence à la porte de l'hôpital : 0 m est la meilleure distance possible, pas une absence de route.
        assertThat(HospitalRecommender.byRoad(shortlist, List.of(OptionalDouble.of(0), OptionalDouble.of(7_000))))
                .hasValueSatisfying(r -> {
                    assertThat(r.hospital()).isEqualTo(FRED_BROOKS);
                    assertThat(r.distanceMeters()).isZero();
                    assertThat(r.degraded()).isFalse();
                });
        assertThat(HospitalRecommender.byRoad(shortlist, List.of(OptionalDouble.empty(), OptionalDouble.empty())))
                .isEmpty();
        assertThatIllegalArgumentException()
                .isThrownBy(() -> HospitalRecommender.byRoad(shortlist, List.of(OptionalDouble.of(1))));
    }

    private static CandidateHospital atCamden(String name, int beds) {
        return new CandidateHospital(UUID.randomUUID(), name, new GeoPoint(51.5390, -0.1426), Set.of("rheumatology"),
                beds);
    }

    @Test
    void equalRoadDistanceIsWonByMoreBedsThenFrenchAlphabeticalName() {
        CandidateHospital ada = atCamden("Hôpital Ada", 2);
        CandidateHospital zoe = atCamden("Hôpital Zoé", 4);
        CandidateHospital babbage = atCamden("Hôpital Babbage", 4);
        List<CandidateHospital> shortlist = List.of(ada, zoe, babbage);
        // Égalité au mètre près : 1 200,3 m et 1 199,8 m s'arrondissent à 1 200 m.
        List<OptionalDouble> distances = List.of(OptionalDouble.of(1_200.3), OptionalDouble.of(1_199.8),
                OptionalDouble.of(1_200.0));

        assertThat(HospitalRecommender.byRoad(shortlist, distances))
                .hasValueSatisfying(r -> assertThat(r.hospital()).isEqualTo(babbage));
        assertThat(HospitalRecommender.byRoad(List.of(zoe, ada), List.of(OptionalDouble.of(1_200),
                OptionalDouble.of(1_200)))).hasValueSatisfying(r -> assertThat(r.hospital()).isEqualTo(zoe));
    }

    @Test
    void shortlistBreaksTiesAtTheKthPlaceLikeTheDecision() {
        CandidateHospital ada = atCamden("Hôpital Ada", 2);
        CandidateHospital zoe = atCamden("Hôpital Zoé", 4);
        CandidateHospital babbage = atCamden("Hôpital Babbage", 4);
        GeoPoint near = new GeoPoint(51.54, -0.14);

        for (List<CandidateHospital> order : List.of(List.of(ada, zoe, babbage), List.of(zoe, babbage, ada),
                List.of(babbage, ada, zoe))) {
            assertThat(HospitalRecommender.shortlist("rheumatology", near, order, 1)).containsExactly(babbage);
            assertThat(HospitalRecommender.shortlist("rheumatology", near, order, 2)).containsExactly(babbage, zoe);
        }
    }

    @Test
    void frenchOrderIgnoresAccentsAndCaseBeforeTheyMatter() {
        CandidateHospital eloise = atCamden("Hôpital Éloïse", 4);
        CandidateHospital emile = atCamden("hôpital Emile", 4);

        assertThat(HospitalRecommender.byRoad(List.of(emile, eloise),
                List.of(OptionalDouble.of(500), OptionalDouble.of(500))))
                .hasValueSatisfying(r -> assertThat(r.hospital()).isEqualTo(eloise));
    }

    @Test
    void crowFlightFallbackAppliesTheSameTieBreak() {
        CandidateHospital ada = atCamden("Hôpital Ada", 2);
        CandidateHospital zoe = atCamden("Hôpital Zoé", 4);
        CandidateHospital babbage = atCamden("Hôpital Babbage", 4);

        assertThat(HospitalRecommender.byCrowFlight(new GeoPoint(51.54, -0.14), List.of(ada, zoe, babbage), 1.3))
                .hasValueSatisfying(r -> {
                    assertThat(r.hospital()).isEqualTo(babbage);
                    assertThat(r.degraded()).isTrue();
                });
    }

    @Test
    void noHospitalReasonDistinguishesMissingSpecialtyFromMissingBeds() {
        assertThat(HospitalRecommender.noHospitalReason("vascular-surgery", SCENARIO))
                .isEqualTo(NoHospitalReason.SPECIALTY_NOT_OFFERED);
        assertThat(HospitalRecommender.noHospitalReason("cardiology", List.of(JULIA_CRUSHER)))
                .isEqualTo(NoHospitalReason.NO_BED_AVAILABLE);
        assertThat(HospitalRecommender.noHospitalReason("cardiology", List.of()))
                .isEqualTo(NoHospitalReason.SPECIALTY_NOT_OFFERED);
    }

    @Test
    void crowFlightFallbackAppliesTheDetourFactorAndIsDegraded() {
        double crow = NEAR_FRED_BROOKS.distanceMetersTo(FRED_BROOKS.location());

        Recommendation recommendation = HospitalRecommender.byCrowFlight(NEAR_FRED_BROOKS,
                List.of(BEVERLY_BASHIR, FRED_BROOKS), 1.3).orElseThrow();

        assertThat(recommendation.hospital()).isEqualTo(FRED_BROOKS);
        assertThat(recommendation.distanceMeters()).isEqualTo(Math.round(crow * 1.3));
        assertThat(recommendation.degraded()).isTrue();
        assertThat(HospitalRecommender.byCrowFlight(NEAR_FRED_BROOKS, List.of(), 1.3)).isEmpty();
        assertThatIllegalArgumentException()
                .isThrownBy(() -> HospitalRecommender.byCrowFlight(NEAR_FRED_BROOKS, List.of(FRED_BROOKS), 0.9));
    }
}
