package com.medhead.registry.domain;

/**
 * État complet d'un agrégat hospitalier à publier sur un topic d'état (AD-4).
 */
public sealed interface HospitalStateEvent permits HospitalProfileChanged, HospitalCapacityChanged {

    /** Hôpital concerné, clé de partition. */
    HospitalId hospitalId();

    /** Version strictement croissante par hôpital et par topic. */
    long version();
}
