package com.medhead.registry.domain;

/**
 * Capacité complète d'un hôpital ({@code medhead.beds.hospital-capacity-changed.v1}).
 */
public record HospitalCapacityChanged(HospitalId hospitalId, long version, int availableBeds)
        implements HospitalStateEvent {

    static HospitalCapacityChanged of(Hospital hospital, long version) {
        return new HospitalCapacityChanged(hospital.id(), version, hospital.availableBeds());
    }
}
