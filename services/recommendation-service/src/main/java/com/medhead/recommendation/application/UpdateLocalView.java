package com.medhead.recommendation.application;

import com.medhead.recommendation.domain.HospitalCapacity;
import com.medhead.recommendation.domain.HospitalProfile;
import com.medhead.recommendation.domain.LocalHospitalView;
import java.util.Objects;
import java.util.UUID;

/**
 * Cas d'usage : appliquer à la copie locale les états reçus des topics d'état (AD-7) ; seule voie d'écriture de la
 * copie.
 */
public class UpdateLocalView {

    private final LocalHospitalView view;

    public UpdateLocalView(LocalHospitalView view) {
        this.view = Objects.requireNonNull(view, "view");
    }

    /** Profil reçu ; ignoré si sa version n'est pas plus récente. */
    public boolean profileChanged(HospitalProfile profile) {
        return view.applyProfile(profile);
    }

    /** Capacité reçue ; ignorée si sa version n'est pas plus récente. */
    public boolean capacityChanged(HospitalCapacity capacity) {
        return view.applyCapacity(capacity);
    }

    /** Tombstone du topic de profil. */
    public boolean profileRemoved(UUID hospitalId) {
        return view.removeProfile(hospitalId);
    }

    /** Tombstone du topic de capacité. */
    public boolean capacityRemoved(UUID hospitalId) {
        return view.removeCapacity(hospitalId);
    }
}
