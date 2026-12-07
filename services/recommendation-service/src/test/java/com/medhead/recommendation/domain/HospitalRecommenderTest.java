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
