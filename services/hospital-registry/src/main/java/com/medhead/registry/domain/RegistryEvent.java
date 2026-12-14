package com.medhead.registry.domain;

/**
 * Événement publié par le registre au travers de l'outbox (AD-6) : état d'un hôpital ou décision de réservation.
 */
public sealed interface RegistryEvent permits HospitalStateEvent, BedReservationDecision {

    /** Hôpital concerné, clé de partition (AD-4). */
    HospitalId hospitalId();
}
