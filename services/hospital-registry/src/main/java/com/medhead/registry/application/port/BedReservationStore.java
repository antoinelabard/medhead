package com.medhead.registry.application.port;

import com.medhead.registry.domain.BedStock;
import com.medhead.registry.domain.HospitalId;
import com.medhead.registry.domain.RegistryEvent;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Port sortant : lits, demandes traitées et outbox, toujours sur le primaire (AD-5, AD-6, AD-13).
 */
public interface BedReservationStore {

    /**
     * Exécute un travail dans une seule transaction du primaire.
     *
     * @param work travail à exécuter
     * @param <T>  type du résultat
     * @return résultat du travail
     */
    <T> T inTransaction(Supplier<T> work);

    /**
     * Enregistre l'identifiant d'une demande dans la transaction courante.
     *
     * @param eventId identifiant CloudEvents de la demande
     * @return faux si la demande a déjà été enregistrée
     */
    boolean markProcessed(UUID eventId);

    /**
     * Lit les lits d'un hôpital, sans verrou.
     *
     * @param hospitalId hôpital
     * @return son stock, vide s'il est inconnu
     */
    Optional<BedStock> findStock(HospitalId hospitalId);

    /**
     * Enregistre un nouveau stock si la capacité n'a pas changé depuis sa lecture (verrouillage optimiste).
     *
     * @param updated                 nouveau stock
     * @param expectedCapacityVersion version lue avant la décision
     * @return faux si une autre écriture a changé la capacité entre-temps
     */
    boolean updateStock(BedStock updated, long expectedCapacityVersion);

    /**
     * Ajoute des événements à l'outbox, dans l'ordre, dans la transaction courante.
     *
     * @param events événements à publier
     */
    void append(List<? extends RegistryEvent> events);
}
