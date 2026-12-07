package com.medhead.registry.domain;

import java.util.Objects;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.Collections;
import java.util.regex.Pattern;

/**
 * Hôpital tel que le registre le connaît : profil (nom, position, spécialités) et capacité (lits disponibles).
 *
 * @param code           code métier, en kebab-case, dont dérive l'identifiant
 * @param name           nom affiché
 * @param latitude       latitude WGS84 en degrés décimaux
 * @param longitude      longitude WGS84 en degrés décimaux
 * @param availableBeds  lits disponibles, jamais négatif
 * @param specialties    codes des spécialités NHS offertes, au moins un, triés
 */
public record Hospital(String code, String name, double latitude, double longitude, int availableBeds,
                       SortedSet<String> specialties) {

    private static final Pattern CODE_PATTERN = Pattern.compile("^[a-z0-9]+(-[a-z0-9]+)*$");

    public Hospital {
        Objects.requireNonNull(code, "code");
        if (!CODE_PATTERN.matcher(code).matches()) {
            throw new IllegalArgumentException("Hospital code must be kebab-case: " + code);
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Hospital " + code + ": name must not be blank");
        }
        if (!(latitude >= -90 && latitude <= 90) || !(longitude >= -180 && longitude <= 180)) {
            throw new IllegalArgumentException("Hospital " + code + ": coordinates out of WGS84 range");
        }
        if (availableBeds < 0) {
            throw new IllegalArgumentException("Hospital " + code + ": available beds must not be negative");
        }
        if (specialties == null || specialties.isEmpty()) {
            throw new IllegalArgumentException("Hospital " + code + ": at least one specialty is required");
        }
        for (String specialty : specialties) {
            if (specialty == null || !CODE_PATTERN.matcher(specialty).matches()) {
                throw new IllegalArgumentException("Hospital " + code + ": invalid specialty code " + specialty);
            }
        }
        specialties = Collections.unmodifiableSortedSet(new TreeSet<>(specialties));
    }

    /**
     * Crée un hôpital à partir d'un ensemble quelconque de spécialités.
     */
    public static Hospital of(String code, String name, double latitude, double longitude, int availableBeds,
                              Set<String> specialties) {
        return new Hospital(code, name, latitude, longitude, availableBeds,
                specialties == null ? null : new TreeSet<>(specialties));
    }

    /** Identifiant dérivé du code métier. */
    public HospitalId id() {
        return HospitalId.fromCode(code);
    }

    /** Vrai si le profil publié (nom, position, spécialités) est identique. */
    public boolean sameProfileAs(Hospital other) {
        return name.equals(other.name) && Double.compare(latitude, other.latitude) == 0
                && Double.compare(longitude, other.longitude) == 0 && specialties.equals(other.specialties);
    }

    /** Vrai si la capacité publiée est identique. */
    public boolean sameCapacityAs(Hospital other) {
        return availableBeds == other.availableBeds;
    }
}
