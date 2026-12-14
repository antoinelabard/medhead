package com.medhead.registry.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * Décision du registre sur une demande de réservation (AD-5) : la confirmation fait foi.
 */
public sealed interface BedReservationDecision extends RegistryEvent
        permits BedReservationConfirmed, BedReservationRejected {

    /** Recommandation à l'origine de la demande. */
    UUID recommendationId();

    /** Instant de la décision. */
    Instant decidedAt();
}
