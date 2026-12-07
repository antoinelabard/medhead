package com.medhead.recommendation.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.medhead.recommendation.application.port.TravelDistancePort;
import com.medhead.recommendation.application.port.TravelDistanceUnavailableException;
import com.medhead.recommendation.domain.GeoPoint;
import com.medhead.recommendation.domain.HospitalCapacity;
import com.medhead.recommendation.domain.HospitalProfile;
import com.medhead.recommendation.domain.LocalHospitalView;
import com.medhead.recommendation.domain.Recommendation;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RecommendHospitalTest {

    private static final GeoPoint EMERGENCY = new GeoPoint(51.5040, 0.1160);
    private static final GeoPoint BECKTON = new GeoPoint(51.5160, 0.0700);
    private static final GeoPoint PLUMSTEAD = new GeoPoint(51.4890, 0.0590);

    private final LocalHospitalView view = new LocalHospitalView();
    private final List<List<GeoPoint>> requests = new ArrayList<>();

    private void hospital(String name, GeoPoint location) {
        UUID id = UUID.randomUUID();
        view.applyProfile(new HospitalProfile(id, 1, name, location, Set.of("neurosurgery")));
        view.applyCapacity(new HospitalCapacity(id, 1, 3));
    }

    private RecommendHospital useCase(TravelDistancePort port, int candidates) {
        return new RecommendHospital(view, (origin, destinations) -> {
            requests.add(destinations);
            return port.distancesMeters(origin, destinations);
        }, new RecommendHospital.Settings(candidates, 1.3));
    }

    @Test
    void roadDistanceOverridesTheCrowFlightOrder() {
        hospital("Beckton", BECKTON);
        hospital("Plumstead", PLUMSTEAD);
        // Beckton est le plus proche à vol d'oiseau mais de l'autre côté de la Tamise.
        TravelDistancePort road = (origin, destinations) -> destinations.stream()
                .map(d -> OptionalDouble.of(d.equals(BECKTON) ? 9_997 : 6_756)).toList();

        Recommendation recommendation = useCase(road, 5).recommend("neurosurgery", EMERGENCY).orElseThrow();

        assertThat(recommendation.hospital().name()).isEqualTo("Plumstead");
        assertThat(recommendation.distanceMeters()).isEqualTo(6_756);
        assertThat(recommendation.degraded()).isFalse();
        assertThat(requests).singleElement().isEqualTo(List.of(BECKTON, PLUMSTEAD));
    }

    @Test
    void onlyTheKClosestByCrowFlightAreSentToRouting() {
        hospital("Beckton", BECKTON);
        hospital("Plumstead", PLUMSTEAD);
        hospital("Loin", new GeoPoint(51.60, -0.40));

        useCase((origin, destinations) -> destinations.stream().map(d -> OptionalDouble.of(1_000)).toList(), 2)
                .recommend("neurosurgery", EMERGENCY);

        assertThat(requests).singleElement().isEqualTo(List.of(BECKTON, PLUMSTEAD));
    }

    @Test
    void routingFailureFallsBackToDegradedCrowFlight() {
        hospital("Beckton", BECKTON);
        hospital("Plumstead", PLUMSTEAD);
        TravelDistancePort failing = (origin, destinations) -> {
            throw new TravelDistanceUnavailableException("down");
        };

        Recommendation recommendation = useCase(failing, 5).recommend("neurosurgery", EMERGENCY).orElseThrow();

        assertThat(recommendation.hospital().name()).isEqualTo("Beckton");
        assertThat(recommendation.degraded()).isTrue();
        assertThat(recommendation.distanceMeters()).isEqualTo(Math.round(EMERGENCY.distanceMetersTo(BECKTON) * 1.3));
    }

    @Test
    void allUnreachableFallsBackToDegradedCrowFlight() {
        hospital("Beckton", BECKTON);
        hospital("Plumstead", PLUMSTEAD);

        Recommendation recommendation = useCase((origin, destinations) -> destinations.stream()
                .map(d -> OptionalDouble.empty()).toList(), 5).recommend("neurosurgery", EMERGENCY).orElseThrow();

        assertThat(recommendation.hospital().name()).isEqualTo("Beckton");
        assertThat(recommendation.degraded()).isTrue();
    }

    @Test
    void settingsRejectAKThatRoutingWouldRefuse() {
        org.assertj.core.api.Assertions.assertThatIllegalArgumentException()
                .isThrownBy(() -> new RecommendHospital.Settings(0, 1.3));
        org.assertj.core.api.Assertions.assertThatIllegalArgumentException()
                .isThrownBy(() -> new RecommendHospital.Settings(100, 1.3));
        assertThat(new RecommendHospital.Settings(99, 1.3).candidates()).isEqualTo(99);
    }

    @Test
    void noCandidateNeverCallsRouting() {
        hospital("Beckton", BECKTON);

        assertThat(useCase((origin, destinations) -> List.of(), 5).recommend("cardiology", EMERGENCY)).isEmpty();
        assertThat(requests).isEmpty();
    }
}
