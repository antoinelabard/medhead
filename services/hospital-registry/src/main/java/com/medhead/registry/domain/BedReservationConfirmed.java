package com.medhead.registry.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Lit réservé ({@code medhead.beds.bed-reservation-confirmed.v1}).
 */
public record BedReservationConfirmed(UUID recommendationId, HospitalId hospitalId, Instant decidedAt)
        implements BedReservationDecision {

    public BedReservationConfirmed {
        Objects.requireNonNull(recommendationId, "recommendationId");
        Objects.requireNonNull(hospitalId, "hospitalId");
        Objects.requireNonNull(decidedAt, "decidedAt");
    }
}
