package com.medhead.recommendation.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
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

    @Test
    void cardiologyNearFredBrooksRecommendsFredBrooks() {
        Recommendation recommendation = HospitalRecommender.recommend("cardiology", new GeoPoint(51.499, -0.119),
                SCENARIO).orElseThrow();

        assertThat(recommendation.hospital()).isEqualTo(FRED_BROOKS);
        assertThat(recommendation.degraded()).isTrue();
        assertThat(recommendation.distanceMeters()).isPositive().isLessThan(500);
    }

    @Test
    void hospitalWithoutBedIsNeverRecommendedEvenWhenClosest() {
        GeoPoint nearJuliaCrusher = new GeoPoint(51.5246, -0.1339);

        assertThat(HospitalRecommender.recommend("cardiology", nearJuliaCrusher, SCENARIO))
                .hasValueSatisfying(r -> assertThat(r.hospital()).isEqualTo(FRED_BROOKS));
    }

    @Test
    void picksTheClosestAmongHospitalsOfferingTheSpecialty() {
        GeoPoint nearBeverlyBashir = new GeoPoint(51.4690, -0.0940);

        assertThat(HospitalRecommender.recommend("immunology", nearBeverlyBashir, SCENARIO))
                .hasValueSatisfying(r -> assertThat(r.hospital()).isEqualTo(BEVERLY_BASHIR));
    }

    @Test
    void noHospitalOfferingTheSpecialtyGivesNoRecommendation() {
        assertThat(HospitalRecommender.recommend("vascular-surgery", new GeoPoint(51.5, -0.1), SCENARIO)).isEmpty();
        assertThat(HospitalRecommender.recommend("cardiology", new GeoPoint(51.5, -0.1), List.of(JULIA_CRUSHER)))
                .isEmpty();
    }
}
