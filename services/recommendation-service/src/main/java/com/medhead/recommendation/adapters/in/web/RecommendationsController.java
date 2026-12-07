package com.medhead.recommendation.adapters.in.web;

import com.medhead.recommendation.adapters.in.web.api.RecommendationsApi;
import com.medhead.recommendation.adapters.in.web.api.model.Recommendation;
import com.medhead.recommendation.adapters.in.web.api.model.RecommendationRequest;
import com.medhead.recommendation.adapters.in.web.api.model.RecommendedHospital;
import com.medhead.recommendation.application.RecommendHospital;
import com.medhead.recommendation.domain.CandidateHospital;
import com.medhead.recommendation.domain.GeoPoint;
import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.annotation.RestController;

/**
 * Adaptateur entrant REST de la recommandation, implémentant l'interface générée depuis le contrat OpenAPI (AD-12).
 * Ni la spécialité ni les coordonnées de l'urgence ne sont journalisées (AD-15).
 */
@RestController
class RecommendationsController implements RecommendationsApi {

    static final URI NO_HOSPITAL_AVAILABLE = URI.create("urn:medhead:problem:no-hospital-available");

    private final RecommendHospital recommendHospital;

    RecommendationsController(RecommendHospital recommendHospital) {
        this.recommendHospital = recommendHospital;
    }

    @Override
    public ResponseEntity<Recommendation> recommendHospital(RecommendationRequest request) {
        GeoPoint emergency = new GeoPoint(request.getLatitude(), request.getLongitude());
        return recommendHospital.recommend(request.getSpecialty(), emergency)
                .map(RecommendationsController::toDto)
                .map(ResponseEntity::ok)
                .orElseThrow(RecommendationsController::noHospitalAvailable);
    }

    private static Recommendation toDto(com.medhead.recommendation.domain.Recommendation recommendation) {
        CandidateHospital hospital = recommendation.hospital();
        return new Recommendation(
                new RecommendedHospital(hospital.hospitalId(), hospital.name(), hospital.location().latitude(),
                        hospital.location().longitude(), hospital.availableBeds()),
                recommendation.distanceMeters(), recommendation.degraded());
    }

    private static ErrorResponseException noHospitalAvailable() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT,
                "Aucun hôpital n'offre la spécialité demandée avec un lit disponible.");
        problem.setType(NO_HOSPITAL_AVAILABLE);
        problem.setTitle("Aucun hôpital disponible");
        return new ErrorResponseException(HttpStatus.UNPROCESSABLE_CONTENT, problem, null);
    }
}
