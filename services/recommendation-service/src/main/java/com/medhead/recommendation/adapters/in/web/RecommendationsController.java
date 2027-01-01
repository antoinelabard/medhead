package com.medhead.recommendation.adapters.in.web;

import com.medhead.recommendation.adapters.in.web.api.RecommendationsApi;
import com.medhead.recommendation.adapters.in.web.api.model.Recommendation;
import com.medhead.recommendation.adapters.in.web.api.model.RecommendationRequest;
import com.medhead.recommendation.adapters.in.web.api.model.RecommendedHospital;
import com.medhead.recommendation.application.RecommendHospital;
import com.medhead.recommendation.application.RecommendationResult;
import com.medhead.recommendation.domain.CandidateHospital;
import com.medhead.recommendation.domain.GeoPoint;
import com.medhead.recommendation.domain.NoHospitalReason;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.annotation.RestController;

/**
 * Adaptateur entrant REST de la recommandation, implémentant l'interface générée depuis le contrat OpenAPI (AD-12).
 * Les refus métier sont des Problem Details RFC 9457 en 422, distingués par leur {@code type}
 * {@code urn:medhead:problem:<code>} (AD-9). Ni la spécialité ni les coordonnées ne sont journalisées ni renvoyées
 * dans un refus (AD-15).
 *
 * <p>Chaque recommandation servie incrémente {@code medhead_recommendations_total}, étiqueté {@code service},
 * {@code degraded} ({@code true} / {@code false}) et {@code reservation} ({@code requested} / {@code not-requested}),
 * sans autre donnée de la requête (AD-15) ; les refus n'y sont pas comptés.
 */
@RestController
class RecommendationsController implements RecommendationsApi {

    static final URI NO_HOSPITAL_AVAILABLE = URI.create("urn:medhead:problem:no-hospital-available");
    static final URI UNKNOWN_SPECIALTY = URI.create("urn:medhead:problem:unknown-specialty");
    static final URI LOCATION_OUT_OF_AREA = URI.create("urn:medhead:problem:location-out-of-area");

    static final String RECOMMENDATIONS = "medhead.recommendations";

    private final RecommendHospital recommendHospital;
    /** Compteurs indexés par [degraded][reservation demandée], déclarés d'avance pour exister à zéro. */
    private final Counter[][] recommendations = new Counter[2][2];

    RecommendationsController(RecommendHospital recommendHospital, MeterRegistry meterRegistry) {
        this.recommendHospital = recommendHospital;
        for (int degraded = 0; degraded < 2; degraded++) {
            for (int requested = 0; requested < 2; requested++) {
                recommendations[degraded][requested] = Counter.builder(RECOMMENDATIONS)
                        .description("Recommandations servies, par repli à vol d'oiseau et demande de réservation")
                        .tag("service", "recommendation-service")
                        .tag("degraded", Boolean.toString(degraded == 1))
                        .tag("reservation", requested == 1 ? "requested" : "not-requested")
                        .register(meterRegistry);
            }
        }
    }

    @Override
    public ResponseEntity<Recommendation> recommendHospital(RecommendationRequest request) {
        GeoPoint emergency = new GeoPoint(request.getLatitude(), request.getLongitude());
        return switch (recommendHospital.recommend(request.getSpecialty(), emergency)) {
            case RecommendationResult.Recommended recommended -> {
                count(recommended);
                yield ResponseEntity.ok(toDto(recommended));
            }
            case RecommendationResult.UnknownSpecialty ignored -> throw refusal(UNKNOWN_SPECIALTY,
                    "Spécialité inconnue", "La spécialité demandée n'appartient pas au référentiel NHS.");
            case RecommendationResult.OutOfArea ignored -> throw refusal(LOCATION_OUT_OF_AREA,
                    "Localisation hors zone", "La position de l'urgence est hors de la zone couverte.");
            case RecommendationResult.NoHospitalAvailable none -> throw noHospitalAvailable(none.reason());
        };
    }

    private void count(RecommendationResult.Recommended recommended) {
        recommendations[recommended.recommendation().degraded() ? 1 : 0][recommended.reservationRequested() ? 1 : 0]
                .increment();
    }

    private static Recommendation toDto(RecommendationResult.Recommended recommended) {
        CandidateHospital hospital = recommended.recommendation().hospital();
        return new Recommendation(recommended.recommendationId(),
                new RecommendedHospital(hospital.hospitalId(), hospital.name(), hospital.location().latitude(),
                        hospital.location().longitude(), hospital.availableBeds()),
                recommended.recommendation().distanceMeters(), recommended.recommendation().degraded(),
                recommended.reservationRequested() ? Recommendation.ReservationEnum.REQUESTED
                        : Recommendation.ReservationEnum.NOT_REQUESTED);
    }

    private static ErrorResponseException noHospitalAvailable(NoHospitalReason reason) {
        ErrorResponseException refusal = switch (reason) {
            case SPECIALTY_NOT_OFFERED -> refusal(NO_HOSPITAL_AVAILABLE, "Aucun hôpital disponible",
                    "Aucun hôpital connu n'offre la spécialité demandée.");
            case NO_BED_AVAILABLE -> refusal(NO_HOSPITAL_AVAILABLE, "Aucun hôpital disponible",
                    "Les hôpitaux qui offrent la spécialité demandée n'ont aucun lit disponible.");
        };
        refusal.getBody().setProperty("reason", switch (reason) {
            case SPECIALTY_NOT_OFFERED -> "specialty-not-offered";
            case NO_BED_AVAILABLE -> "no-bed-available";
        });
        return refusal;
    }

    private static ErrorResponseException refusal(URI type, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, detail);
        problem.setType(type);
        problem.setTitle(title);
        return new ErrorResponseException(HttpStatus.UNPROCESSABLE_CONTENT, problem, null);
    }
}
