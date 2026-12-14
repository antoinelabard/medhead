package com.medhead.registry.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Réservation refusée ({@code medhead.beds.bed-reservation-rejected.v1}).
 */
public record BedReservationRejected(UUID recommendationId, HospitalId hospitalId, Reason reason, Instant decidedAt)
        implements BedReservationDecision {

    public BedReservationRejected {
        Objects.requireNonNull(recommendationId, "recommendationId");
        Objects.requireNonNull(hospitalId, "hospitalId");
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(decidedAt, "decidedAt");
    }

    /** Motif du refus, code publié dans l'événement. */
    public enum Reason {
        /** L'hôpital n'a plus aucun lit disponible. */
        NO_BED_AVAILABLE("no-bed-available"),
        /** L'hôpital est inconnu du registre. */
        UNKNOWN_HOSPITAL("unknown-hospital");

        private final String code;

        Reason(String code) {
            this.code = code;
        }

        /** Code du motif dans le JSON Schema. */
        public String code() {
            return code;
        }
    }
}
