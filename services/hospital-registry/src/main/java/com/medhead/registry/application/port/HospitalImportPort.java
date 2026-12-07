package com.medhead.registry.application.port;

import com.medhead.registry.domain.Hospital;
import java.util.List;

/**
 * Port entrant : seule porte d'entrée des hôpitaux dans le registre, factices compris (AD-18).
 */
public interface HospitalImportPort {

    /**
     * Enregistre ou met à jour chaque hôpital et publie ses états modifiés.
     * Chaque hôpital est écrit avec ses lignes d'outbox dans une seule transaction (AD-6) ;
     * un hôpital inchangé ne produit aucune écriture.
     *
     * @param hospitals hôpitaux à importer, déjà validés par le domaine
     * @return nombre d'hôpitaux créés ou modifiés
     */
    int importHospitals(List<Hospital> hospitals);
}
