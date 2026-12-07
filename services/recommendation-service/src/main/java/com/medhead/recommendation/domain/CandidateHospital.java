package com.medhead.recommendation.domain;

import java.util.Set;
import java.util.UUID;

/**
 * Hôpital candidat : profil et capacité tous deux connus.
 */
public record CandidateHospital(UUID hospitalId, String name, GeoPoint location, Set<String> specialties,
                                int availableBeds) {

    public CandidateHospital {
        specialties = Set.copyOf(specialties);
    }
}
