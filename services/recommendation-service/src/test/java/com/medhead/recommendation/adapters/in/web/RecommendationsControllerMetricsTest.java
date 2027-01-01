package com.medhead.recommendation.adapters.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.medhead.recommendation.adapters.in.web.api.model.RecommendationRequest;
import com.medhead.recommendation.application.RecommendHospital;
import com.medhead.recommendation.application.port.TravelDistancePort;
import com.medhead.recommendation.application.port.TravelDistanceUnavailableException;
import com.medhead.recommendation.domain.GeoPoint;
import com.medhead.recommendation.domain.HospitalCapacity;
import com.medhead.recommendation.domain.HospitalProfile;
import com.medhead.recommendation.domain.LocalHospitalView;
import com.medhead.recommendation.domain.ServiceArea;
import com.medhead.recommendation.domain.Specialty;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.util.List;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.web.ErrorResponseException;

/**
 * Compteur des recommandations servies, par {@code degraded} et {@code reservation}, sans Spring : le contrôleur
 * autour du vrai cas d'usage, avec des ports factices.
 */
class RecommendationsControllerMetricsTest {

    private static final ServiceArea GREATER_LONDON = new ServiceArea(51.28554, 51.69344, -0.511482, 0.335437);
    private static final RecommendationRequest REQUEST = new RecommendationRequest("neurosurgery", 51.5040, 0.1160);
    private static final TravelDistancePort ROAD = (origin, destinations) ->
            destinations.stream().map(d -> OptionalDouble.of(1_000)).toList();
    private static final TravelDistancePort DOWN = (origin, destinations) -> {
        throw new TravelDistanceUnavailableException("down");
    };

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final LocalHospitalView view = new LocalHospitalView();

    RecommendationsControllerMetricsTest() {
        UUID id = UUID.randomUUID();
        view.applyProfile(new HospitalProfile(id, 1, "Beckton", new GeoPoint(51.5160, 0.0700), Set.of("neurosurgery")));
        view.applyCapacity(new HospitalCapacity(id, 1, 3));
    }

    private RecommendationsController controller(TravelDistancePort routing, boolean acknowledged) {
        return new RecommendationsController(new RecommendHospital(view, routing,
                () -> List.of(new Specialty("neurosurgery", "Groupe chirurgical", "Neurochirurgie")), GREATER_LONDON,
                request -> acknowledged, Clock.systemUTC(), new RecommendHospital.Settings(5, 1.3)), meters);
    }

    private double count(String degraded, String reservation) {
        return meters.get(RecommendationsController.RECOMMENDATIONS).tag("service", "recommendation-service")
                .tag("degraded", degraded).tag("reservation", reservation).counter().count();
    }

    @Test
    void countsEachServedRecommendationByDegradedAndReservation() {
        controller(ROAD, true).recommendHospital(REQUEST);
        controller(ROAD, true).recommendHospital(REQUEST);
        controller(DOWN, true).recommendHospital(REQUEST);
        controller(DOWN, false).recommendHospital(REQUEST);

        assertThat(count("false", "requested")).isEqualTo(2);
        assertThat(count("true", "requested")).isEqualTo(1);
        assertThat(count("true", "not-requested")).isEqualTo(1);
        assertThat(count("false", "not-requested")).isZero();
    }

    @Test
    void refusalsAreNotCountedAndNoTagCarriesRequestData() {
        assertThatThrownBy(() -> controller(ROAD, true)
                .recommendHospital(new RecommendationRequest("neurosurgery", 48.85, 2.35)))
                .isInstanceOf(ErrorResponseException.class);

        assertThat(meters.get(RecommendationsController.RECOMMENDATIONS).counters())
                .hasSize(4).allSatisfy(counter -> assertThat(counter.count()).isZero());
        assertThat(meters.getMeters()).flatMap(meter -> meter.getId().getTags())
                .allSatisfy(tag -> assertThat(tag.getKey()).isIn("service", "degraded", "reservation"));
        assertThat(meters.getMeters()).extracting(Meter::getId).extracting(Meter.Id::getName)
                .containsOnly(RecommendationsController.RECOMMENDATIONS);
    }
}
