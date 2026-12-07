package com.medhead.registry.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RegisteredHospitalTest {

    private static Hospital fredBrooks(String name, int beds) {
        return Hospital.of("fred-brooks", name, 51.498, -0.1186, beds, Set.of("cardiology", "immunology"));
    }

    @Test
    void registeringPublishesBothStatesInVersionOne() {
        RegisteredHospital.Change change = RegisteredHospital.register(fredBrooks("Hôpital Fred Brooks", 2));

        assertThat(change.hospital().profileVersion()).isEqualTo(1);
        assertThat(change.hospital().capacityVersion()).isEqualTo(1);
        assertThat(change.events()).containsExactly(
                new HospitalProfileChanged(HospitalId.fromCode("fred-brooks"), 1, "Hôpital Fred Brooks", 51.498,
                        -0.1186, List.of("cardiology", "immunology")),
                new HospitalCapacityChanged(HospitalId.fromCode("fred-brooks"), 1, 2));
    }

    @Test
    void unchangedDataProducesNoChange() {
        RegisteredHospital registered = new RegisteredHospital(fredBrooks("Hôpital Fred Brooks", 2), 3, 7);

        assertThat(registered.update(fredBrooks("Hôpital Fred Brooks", 2))).isEmpty();
    }

    @Test
    void capacityChangeBumpsOnlyTheCapacityVersion() {
        RegisteredHospital registered = new RegisteredHospital(fredBrooks("Hôpital Fred Brooks", 2), 3, 7);

        RegisteredHospital.Change change = registered.update(fredBrooks("Hôpital Fred Brooks", 1)).orElseThrow();

        assertThat(change.hospital().profileVersion()).isEqualTo(3);
        assertThat(change.hospital().capacityVersion()).isEqualTo(8);
        assertThat(change.events()).containsExactly(new HospitalCapacityChanged(HospitalId.fromCode("fred-brooks"), 8, 1));
    }

    @Test
    void profileChangeBumpsOnlyTheProfileVersion() {
        RegisteredHospital registered = new RegisteredHospital(fredBrooks("Hôpital Fred Brooks", 2), 3, 7);

        RegisteredHospital.Change change = registered.update(fredBrooks("Fred Brooks", 2)).orElseThrow();

        assertThat(change.hospital().profileVersion()).isEqualTo(4);
        assertThat(change.hospital().capacityVersion()).isEqualTo(7);
        assertThat(change.events()).singleElement().isInstanceOf(HospitalProfileChanged.class)
                .extracting(HospitalStateEvent::version).isEqualTo(4L);
    }

    @Test
    void refusesToUpdateAnotherHospital() {
        RegisteredHospital registered = new RegisteredHospital(fredBrooks("Hôpital Fred Brooks", 2), 1, 1);
        Hospital other = Hospital.of("julia-crusher", "Hôpital Julia Crusher", 51.52, -0.13, 0, Set.of("cardiology"));

        assertThatIllegalArgumentException().isThrownBy(() -> registered.update(other));
    }
}
