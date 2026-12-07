package com.medhead.recommendation.domain;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Profil d'un hôpital reçu de {@code medhead.hospitals.hospital-profile-changed.v1}.
 *
 * @param hospitalId  identifiant de l'hôpital
 * @param version     version du profil, croissante par hôpital
 * @param name        nom affiché
 * @param location    position de l'hôpital
 * @param specialties codes des spécialités offertes
 */
public record HospitalProfile(UUID hospitalId, long version, String name, GeoPoint location, Set<String> specialties) {

    public HospitalProfile {
        Objects.requireNonNull(hospitalId, "hospitalId");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(location, "location");
        specialties = Set.copyOf(specialties);
    }
}
