package com.medhead.registry.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Hôpital enregistré avec la dernière version publiée de chacun de ses états (AD-4).
 *
 * @param hospital        données actuelles
 * @param profileVersion  version du dernier profil publié
 * @param capacityVersion version de la dernière capacité publiée
 */
public record RegisteredHospital(Hospital hospital, long profileVersion, long capacityVersion) {

    public RegisteredHospital {
        Objects.requireNonNull(hospital, "hospital");
        if (profileVersion < 1 || capacityVersion < 1) {
            throw new IllegalArgumentException("Versions start at 1 for hospital " + hospital.code());
        }
    }

    /**
     * Enregistre un nouvel hôpital : ses deux états sont publiés en version 1.
     */
    public static Change register(Hospital hospital) {
        RegisteredHospital registered = new RegisteredHospital(hospital, 1, 1);
        return new Change(registered, List.of(
                HospitalProfileChanged.of(hospital, 1), HospitalCapacityChanged.of(hospital, 1)));
    }

    /**
     * Applique de nouvelles données : seul l'état modifié change de version et est publié.
     *
     * @return le changement, vide si rien ne diffère
     */
    public Optional<Change> update(Hospital updated) {
        if (!updated.code().equals(hospital.code())) {
            throw new IllegalArgumentException("Cannot update " + hospital.code() + " with " + updated.code());
        }
        List<HospitalStateEvent> events = new ArrayList<>(2);
        long newProfileVersion = profileVersion;
        long newCapacityVersion = capacityVersion;
        if (!updated.sameProfileAs(hospital)) {
            newProfileVersion++;
            events.add(HospitalProfileChanged.of(updated, newProfileVersion));
        }
        if (!updated.sameCapacityAs(hospital)) {
            newCapacityVersion++;
            events.add(HospitalCapacityChanged.of(updated, newCapacityVersion));
        }
        if (events.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new Change(new RegisteredHospital(updated, newProfileVersion, newCapacityVersion), events));
    }

    /**
     * Nouvel état à enregistrer et événements à publier dans la même transaction (AD-6).
     */
    public record Change(RegisteredHospital hospital, List<HospitalStateEvent> events) {

        public Change {
            Objects.requireNonNull(hospital, "hospital");
            events = List.copyOf(events);
        }
    }
}
