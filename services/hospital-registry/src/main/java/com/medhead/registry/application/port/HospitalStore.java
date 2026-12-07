package com.medhead.registry.application.port;

import com.medhead.registry.domain.RegisteredHospital;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Port sortant : stockage des hôpitaux et de l'outbox, sur le chemin d'écriture (AD-6, AD-13).
 */
public interface HospitalStore {

    /**
     * Exécute un travail dans une seule transaction de la base primaire.
     *
     * @param work travail à exécuter
     * @param <T>  type du résultat
     * @return résultat du travail
     */
    <T> T inTransaction(Supplier<T> work);

    /**
     * Lit un hôpital et verrouille sa ligne jusqu'à la fin de la transaction.
     *
     * @param code code métier
     * @return l'hôpital enregistré, vide s'il est inconnu
     */
    Optional<RegisteredHospital> findByCodeForUpdate(String code);

    /**
     * Enregistre le nouvel état de l'hôpital et ajoute ses événements à l'outbox, dans la transaction courante.
     *
     * @param change état et événements à enregistrer
     */
    void save(RegisteredHospital.Change change);
}
