package com.medhead.recommendation.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Demande de réservation d'un lit, publiée après une recommandation (AD-5). Ni coordonnées ni donnée patient (AD-4).
 *
 * @param recommendationId identifiant de la recommandation, renvoyé à l'appelant
 * @param hospitalId       hôpital recommandé
 * @param specialty        spécialité demandée
 * @param requestedAt      instant de la demande
 */
public record BedReservationRequest(UUID recommendationId, UUID hospitalId, String specialty, Instant requestedAt) {

    public BedReservationRequest {
        Objects.requireNonNull(recommendationId, "recommendationId");
        Objects.requireNonNull(hospitalId, "hospitalId");
        Objects.requireNonNull(specialty, "specialty");
        Objects.requireNonNull(requestedAt, "requestedAt");
    }
}
