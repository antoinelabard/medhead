package com.medhead.registry.application.port;

import com.medhead.registry.domain.BedReservationDecision;
import com.medhead.registry.domain.BedReservationRequest;
import java.util.Optional;

/**
 * Port entrant : décision du registre sur une demande de réservation de lit (AD-5).
 */
public interface BedReservationPort {

    /**
     * Confirme ou rejette la demande. La décision, l'identifiant de la demande et le nouvel état de capacité sont
     * enregistrés dans une seule transaction du primaire, avec leurs lignes d'outbox (AD-6, AD-13).
     *
     * @param request demande reçue
     * @return la décision, vide si cette demande a déjà été traitée
     */
    Optional<BedReservationDecision> process(BedReservationRequest request);
}
