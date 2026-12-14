package com.medhead.registry.domain;

import java.util.Objects;
import java.util.UUID;

/**
 * Demande de réservation d'un lit reçue de {@code medhead.beds.bed-reservation-requested.v1} (AD-5).
 *
 * @param eventId          identifiant CloudEvents de la demande, clé d'idempotence
 * @param recommendationId recommandation à l'origine de la demande
 * @param hospitalId       hôpital recommandé
 */
public record BedReservationRequest(UUID eventId, UUID recommendationId, HospitalId hospitalId) {

    public BedReservationRequest {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(recommendationId, "recommendationId");
        Objects.requireNonNull(hospitalId, "hospitalId");
    }
}
