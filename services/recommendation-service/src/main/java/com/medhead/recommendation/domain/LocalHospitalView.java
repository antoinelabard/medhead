package com.medhead.recommendation.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Copie locale, en mémoire, de l'état actuel des hôpitaux nécessaire à la recommandation (AD-7). Elle n'est
 * modifiée que par les événements reçus : chaque topic d'état a sa version par hôpital, et un message de version
 * inférieure ou égale à la version connue est ignoré (AD-4). Un tombstone retire l'état mais garde sa version, pour
 * qu'un message plus ancien ne le fasse pas revenir. Un hôpital n'est candidat qu'avec son profil et sa capacité.
 */
public final class LocalHospitalView {

    private final Map<UUID, Entry> entries = new ConcurrentHashMap<>();

    /**
     * Applique un profil reçu.
     *
     * @return vrai si la copie a changé
     */
    public boolean applyProfile(HospitalProfile profile) {
        Objects.requireNonNull(profile, "profile");
        return update(profile.hospitalId(), entry -> profile.version() > entry.profileVersion
                ? entry.withProfile(profile, profile.version()) : null);
    }

    /**
     * Applique une capacité reçue.
     *
     * @return vrai si la copie a changé
     */
    public boolean applyCapacity(HospitalCapacity capacity) {
        Objects.requireNonNull(capacity, "capacity");
        return update(capacity.hospitalId(), entry -> capacity.version() > entry.capacityVersion
                ? entry.withCapacity(capacity, capacity.version()) : null);
    }

    /** Applique un tombstone du topic de profil : l'hôpital n'est plus candidat. */
    public boolean removeProfile(UUID hospitalId) {
        return update(hospitalId, entry -> entry.profile == null ? null
                : entry.withProfile(null, entry.profileVersion));
    }

    /** Applique un tombstone du topic de capacité : l'hôpital n'est plus candidat. */
    public boolean removeCapacity(UUID hospitalId) {
        return update(hospitalId, entry -> entry.capacity == null ? null
                : entry.withCapacity(null, entry.capacityVersion));
    }

    /** Hôpitaux dont le profil et la capacité sont connus. */
    public List<CandidateHospital> candidates() {
        List<CandidateHospital> candidates = new ArrayList<>();
        for (Entry entry : entries.values()) {
            if (entry.profile != null && entry.capacity != null) {
                candidates.add(new CandidateHospital(entry.profile.hospitalId(), entry.profile.name(),
                        entry.profile.location(), entry.profile.specialties(), entry.capacity.availableBeds()));
            }
        }
        return candidates;
    }

    private boolean update(UUID hospitalId, Function<Entry, Entry> change) {
        Objects.requireNonNull(hospitalId, "hospitalId");
        boolean[] changed = {false};
        entries.compute(hospitalId, (id, current) -> {
            Entry entry = current == null ? Entry.EMPTY : current;
            Entry next = change.apply(entry);
            if (next == null) {
                return current;
            }
            changed[0] = true;
            return next;
        });
        return changed[0];
    }

    private record Entry(HospitalProfile profile, long profileVersion, HospitalCapacity capacity,
                         long capacityVersion) {

        static final Entry EMPTY = new Entry(null, 0, null, 0);

        Entry withProfile(HospitalProfile newProfile, long version) {
            return new Entry(newProfile, version, capacity, capacityVersion);
        }

        Entry withCapacity(HospitalCapacity newCapacity, long version) {
            return new Entry(profile, profileVersion, newCapacity, version);
        }
    }
}
