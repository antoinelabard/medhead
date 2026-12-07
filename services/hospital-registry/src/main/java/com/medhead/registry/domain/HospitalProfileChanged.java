package com.medhead.registry.domain;

import java.util.List;

/**
 * Profil complet d'un hôpital ({@code medhead.hospitals.hospital-profile-changed.v1}).
 */
public record HospitalProfileChanged(HospitalId hospitalId, long version, String name, double latitude,
                                     double longitude, List<String> specialties) implements HospitalStateEvent {

    public HospitalProfileChanged {
        specialties = List.copyOf(specialties);
    }

    static HospitalProfileChanged of(Hospital hospital, long version) {
        return new HospitalProfileChanged(hospital.id(), version, hospital.name(), hospital.latitude(),
                hospital.longitude(), List.copyOf(hospital.specialties()));
    }
}
