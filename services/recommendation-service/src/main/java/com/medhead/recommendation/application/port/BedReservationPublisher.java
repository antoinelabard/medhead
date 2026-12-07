package com.medhead.recommendation.application.port;

import com.medhead.recommendation.domain.BedReservationRequest;

/**
 * Port sortant : publication de la demande de réservation d'un lit (AD-5).
 */
public interface BedReservationPublisher {

    /**
     * Publie la demande et attend l'accusé du bus, dans un délai borné ; ne lève jamais d'exception.
     *
     * @param request demande à publier
     * @return vrai si le bus a accusé réception dans le délai ; faux sinon (la demande n'est alors pas considérée
     *         comme faite, même si elle peut arriver plus tard)
     */
    boolean publish(BedReservationRequest request);
}
