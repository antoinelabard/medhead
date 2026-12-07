package com.medhead.recommendation.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.medhead.recommendation.application.port.BedReservationPublisher;
import com.medhead.recommendation.application.port.TravelDistancePort;
import com.medhead.recommendation.application.port.TravelDistanceUnavailableException;
import com.medhead.recommendation.domain.BedReservationRequest;
import com.medhead.recommendation.domain.GeoPoint;
import com.medhead.recommendation.domain.HospitalCapacity;
import com.medhead.recommendation.domain.HospitalProfile;
import com.medhead.recommendation.domain.LocalHospitalView;
import com.medhead.recommendation.domain.NoHospitalReason;
import com.medhead.recommendation.domain.Recommendation;
import com.medhead.recommendation.domain.ServiceArea;
import com.medhead.recommendation.domain.Specialty;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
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
    private static final Instant NOW = Instant.parse("2026-12-07T10:15:30Z");

    private final LocalHospitalView view = new LocalHospitalView();
    private final List<List<GeoPoint>> requests = new ArrayList<>();
    private final List<BedReservationRequest> published = new ArrayList<>();
    private boolean acknowledged = true;
    private final BedReservationPublisher publisher = request -> {
        published.add(request);
        return acknowledged;
    };

    private void hospital(String name, GeoPoint location) {
        UUID id = UUID.randomUUID();
        view.applyProfile(new HospitalProfile(id, 1, name, location, Set.of("neurosurgery")));
        view.applyCapacity(new HospitalCapacity(id, 1, 3));
    }

    private static final ServiceArea GREATER_LONDON = new ServiceArea(51.28554, 51.69344, -0.511482, 0.335437);
    private static final List<Specialty> CATALOG = List.of(
            new Specialty("neurosurgery", "Groupe chirurgical", "Neurochirurgie"),
            new Specialty("cardiology", "Groupe de médecine générale", "Cardiologie"));

    private RecommendHospital useCase(TravelDistancePort port, int candidates) {
        return new RecommendHospital(view, (origin, destinations) -> {
            requests.add(destinations);
            return port.distancesMeters(origin, destinations);
        }, () -> CATALOG, GREATER_LONDON, publisher, Clock.fixed(NOW, ZoneOffset.UTC),
                new RecommendHospital.Settings(candidates, 1.3));
    }

    private static Recommendation recommended(RecommendationResult result) {
        assertThat(result).isInstanceOf(RecommendationResult.Recommended.class);
        return ((RecommendationResult.Recommended) result).recommendation();
    }

    private static final TravelDistancePort NEVER_CALLED = (origin, destinations) -> {
        throw new AssertionError("routing must not be called");
    };

    @Test
    void everyRecommendationPublishesOneReservationRequestWithItsIdentifier() {
        hospital("Beckton", BECKTON);
        TravelDistancePort road = (origin, destinations) -> destinations.stream().map(d -> OptionalDouble.of(1_000)).toList();

        RecommendationResult.Recommended result = (RecommendationResult.Recommended) useCase(road, 5)
                .recommend("neurosurgery", EMERGENCY);

        assertThat(result.reservationRequested()).isTrue();
        assertThat(published).singleElement().satisfies(request -> {
            assertThat(request.recommendationId()).isEqualTo(result.recommendationId());
            assertThat(request.hospitalId()).isEqualTo(result.recommendation().hospital().hospitalId());
            assertThat(request.specialty()).isEqualTo("neurosurgery");
            assertThat(request.requestedAt()).isEqualTo(NOW);
        });
    }

    @Test
    void unacknowledgedRequestStillReturnsTheRecommendationAsNotRequested() {
        hospital("Beckton", BECKTON);
        acknowledged = false;

        RecommendationResult result = useCase((origin, destinations) -> {
            throw new TravelDistanceUnavailableException("down");
        }, 5).recommend("neurosurgery", EMERGENCY);

        assertThat(result).isInstanceOfSatisfying(RecommendationResult.Recommended.class, r -> {
            assertThat(r.reservationRequested()).isFalse();
            assertThat(r.recommendation().degraded()).isTrue();
        });
        assertThat(published).hasSize(1);
    }

    @Test
    void aPublisherThatThrowsStillReturnsTheRecommendation() {
        hospital("Beckton", BECKTON);
        RecommendHospital useCase = new RecommendHospital(view,
                (origin, destinations) -> destinations.stream().map(d -> OptionalDouble.of(1_000)).toList(),
                () -> CATALOG, GREATER_LONDON, request -> {
                    throw new IllegalStateException("publisher bug");
                }, Clock.fixed(NOW, ZoneOffset.UTC), new RecommendHospital.Settings(5, 1.3));

        assertThat(useCase.recommend("neurosurgery", EMERGENCY))
                .isInstanceOfSatisfying(RecommendationResult.Recommended.class,
                        r -> assertThat(r.reservationRequested()).isFalse());
    }

    @Test
    void refusalsNeverPublish() {
        UUID id = UUID.randomUUID();
        view.applyProfile(new HospitalProfile(id, 1, "Sans lit", BECKTON, Set.of("cardiology")));
        view.applyCapacity(new HospitalCapacity(id, 1, 0));

        useCase(NEVER_CALLED, 5).recommend("made-up-specialty", EMERGENCY);
        useCase(NEVER_CALLED, 5).recommend("neurosurgery", new GeoPoint(48.85, 2.35));
        useCase(NEVER_CALLED, 5).recommend("cardiology", EMERGENCY);

        assertThat(published).isEmpty();
    }

    @Test
    void unknownSpecialtyIsRefusedBeforeAnySearch() {
        hospital("Beckton", BECKTON);

        assertThat(useCase(NEVER_CALLED, 5).recommend("made-up-specialty", EMERGENCY))
                .isInstanceOf(RecommendationResult.UnknownSpecialty.class);
        assertThat(useCase(NEVER_CALLED, 5).recommend("made-up-specialty", new GeoPoint(48.85, 2.35)))
                .as("la spécialité est contrôlée avant la zone")
                .isInstanceOf(RecommendationResult.UnknownSpecialty.class);
    }

    @Test
    void locationOutsideTheServiceAreaIsRefusedWithoutRouting() {
        hospital("Beckton", BECKTON);

        assertThat(useCase(NEVER_CALLED, 5).recommend("neurosurgery", new GeoPoint(48.85, 2.35)))
                .isInstanceOf(RecommendationResult.OutOfArea.class);
        assertThat(requests).isEmpty();
    }

    @Test
    void noHospitalCarriesItsReason() {
        UUID id = UUID.randomUUID();
        view.applyProfile(new HospitalProfile(id, 1, "Sans lit", BECKTON, Set.of("cardiology")));
        view.applyCapacity(new HospitalCapacity(id, 1, 0));

        assertThat(useCase(NEVER_CALLED, 5).recommend("cardiology", EMERGENCY))
                .isEqualTo(new RecommendationResult.NoHospitalAvailable(NoHospitalReason.NO_BED_AVAILABLE));
        assertThat(useCase(NEVER_CALLED, 5).recommend("neurosurgery", EMERGENCY))
                .isEqualTo(new RecommendationResult.NoHospitalAvailable(NoHospitalReason.SPECIALTY_NOT_OFFERED));
    }

    @Test
    void roadDistanceOverridesTheCrowFlightOrder() {
        hospital("Beckton", BECKTON);
        hospital("Plumstead", PLUMSTEAD);
        // Beckton est le plus proche à vol d'oiseau mais de l'autre côté de la Tamise.
        TravelDistancePort road = (origin, destinations) -> destinations.stream()
                .map(d -> OptionalDouble.of(d.equals(BECKTON) ? 9_997 : 6_756)).toList();

        Recommendation recommendation = recommended(useCase(road, 5).recommend("neurosurgery", EMERGENCY));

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

        Recommendation recommendation = recommended(useCase(failing, 5).recommend("neurosurgery", EMERGENCY));

        assertThat(recommendation.hospital().name()).isEqualTo("Beckton");
        assertThat(recommendation.degraded()).isTrue();
        assertThat(recommendation.distanceMeters()).isEqualTo(Math.round(EMERGENCY.distanceMetersTo(BECKTON) * 1.3));
    }

    @Test
    void allUnreachableFallsBackToDegradedCrowFlight() {
        hospital("Beckton", BECKTON);
        hospital("Plumstead", PLUMSTEAD);

        Recommendation recommendation = recommended(useCase((origin, destinations) -> destinations.stream()
                .map(d -> OptionalDouble.empty()).toList(), 5).recommend("neurosurgery", EMERGENCY));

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

        assertThat(useCase((origin, destinations) -> List.of(), 5).recommend("cardiology", EMERGENCY))
                .isInstanceOf(RecommendationResult.NoHospitalAvailable.class);
        assertThat(requests).isEmpty();
    }
}
