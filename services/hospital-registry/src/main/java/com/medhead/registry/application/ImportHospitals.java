package com.medhead.registry.application;

import com.medhead.registry.application.port.HospitalImportPort;
import com.medhead.registry.application.port.HospitalStore;
import com.medhead.registry.domain.Hospital;
import com.medhead.registry.domain.RegisteredHospital;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Cas d'usage : importer des hôpitaux dans le registre (AD-18).
 */
public class ImportHospitals implements HospitalImportPort {

    private final HospitalStore store;

    public ImportHospitals(HospitalStore store) {
        this.store = Objects.requireNonNull(store, "store");
    }

    @Override
    public int importHospitals(List<Hospital> hospitals) {
        Set<String> codes = new HashSet<>();
        for (Hospital hospital : hospitals) {
            if (!codes.add(hospital.code())) {
                throw new IllegalArgumentException("Duplicate hospital code in import: " + hospital.code());
            }
        }
        int changed = 0;
        for (Hospital hospital : hospitals) {
            if (store.inTransaction(() -> importOne(hospital))) {
                changed++;
            }
        }
        return changed;
    }

    private boolean importOne(Hospital hospital) {
        Optional<RegisteredHospital.Change> change = store.findByCodeForUpdate(hospital.code())
                .map(existing -> existing.update(hospital))
                .orElseGet(() -> Optional.of(RegisteredHospital.register(hospital)));
        change.ifPresent(store::save);
        return change.isPresent();
    }
}
