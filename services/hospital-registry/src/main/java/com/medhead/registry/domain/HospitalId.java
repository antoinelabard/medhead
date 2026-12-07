package com.medhead.registry.domain;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;

/**
 * Identifiant d'un hôpital, dérivé de façon déterministe de son code métier (AD-18) : stable entre
 * redémarrages et entre environnements.
 *
 * @param value UUID de l'hôpital
 */
public record HospitalId(UUID value) {

    public HospitalId {
        Objects.requireNonNull(value, "value");
    }

    /**
     * Dérive l'identifiant d'un code métier.
     *
     * @param code code métier de l'hôpital
     * @return identifiant toujours identique pour un même code
     */
    public static HospitalId fromCode(String code) {
        Objects.requireNonNull(code, "code");
        return new HospitalId(UUID.nameUUIDFromBytes(("medhead:hospital:" + code).getBytes(StandardCharsets.UTF_8)));
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
