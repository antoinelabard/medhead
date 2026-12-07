package com.medhead.registry.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.medhead.registry.application.port.HospitalStore;
import com.medhead.registry.domain.Hospital;
import com.medhead.registry.domain.HospitalCapacityChanged;
import com.medhead.registry.domain.HospitalStateEvent;
import com.medhead.registry.domain.RegisteredHospital;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

class ImportHospitalsTest {

    private final InMemoryStore store = new InMemoryStore();
    private final ImportHospitals importHospitals = new ImportHospitals(store);

    private static Hospital hospital(String code, int beds) {
        return Hospital.of(code, "Hôpital " + code, 51.5, -0.1, beds, Set.of("cardiology"));
    }

    @Test
    void firstImportRegistersEveryHospitalWithBothStates() {
        int changed = importHospitals.importHospitals(List.of(hospital("a", 1), hospital("b", 0)));

        assertThat(changed).isEqualTo(2);
        assertThat(store.outbox).hasSize(4);
        assertThat(store.transactions).isEqualTo(2);
    }

    @Test
    void reimportingTheSameDataWritesNothing() {
        importHospitals.importHospitals(List.of(hospital("a", 1)));
        store.outbox.clear();

        int changed = importHospitals.importHospitals(List.of(hospital("a", 1)));

        assertThat(changed).isZero();
        assertThat(store.outbox).isEmpty();
    }

    @Test
    void changedCapacityPublishesOnlyTheCapacity() {
        importHospitals.importHospitals(List.of(hospital("a", 1)));
        store.outbox.clear();

        importHospitals.importHospitals(List.of(hospital("a", 3)));

        assertThat(store.outbox).singleElement().isEqualTo(
                new HospitalCapacityChanged(hospital("a", 3).id(), 2, 3));
    }

    @Test
    void rejectsDuplicateCodesBeforeWritingAnything() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> importHospitals.importHospitals(List.of(hospital("a", 1), hospital("a", 2))))
                .withMessageContaining("a");
        assertThat(store.transactions).isZero();
    }

    /** Faux stockage en mémoire qui compte les transactions. */
    private static final class InMemoryStore implements HospitalStore {

        final Map<String, RegisteredHospital> hospitals = new HashMap<>();
        final List<HospitalStateEvent> outbox = new ArrayList<>();
        int transactions;

        @Override
        public <T> T inTransaction(Supplier<T> work) {
            transactions++;
            return work.get();
        }

        @Override
        public Optional<RegisteredHospital> findByCodeForUpdate(String code) {
            return Optional.ofNullable(hospitals.get(code));
        }

        @Override
        public void save(RegisteredHospital.Change change) {
            hospitals.put(change.hospital().hospital().code(), change.hospital());
            outbox.addAll(change.events());
        }
    }
}
