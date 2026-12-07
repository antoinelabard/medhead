package com.medhead.recommendation.domain;

/**
 * Motif de l'absence d'hôpital convenable (AD-9).
 */
public enum NoHospitalReason {

    /** Aucun hôpital connu n'offre la spécialité. */
    SPECIALTY_NOT_OFFERED,

    /** Des hôpitaux offrent la spécialité, mais aucun n'a de lit disponible. */
    NO_BED_AVAILABLE
}
