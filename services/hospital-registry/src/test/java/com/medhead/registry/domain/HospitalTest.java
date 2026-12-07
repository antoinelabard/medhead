package com.medhead.registry.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.Set;
import org.junit.jupiter.api.Test;

class HospitalTest {

    private static Hospital fredBrooks(int beds) {
        return Hospital.of("fred-brooks", "Hôpital Fred Brooks", 51.498, -0.1186, beds, Set.of("immunology", "cardiology"));
    }

    @Test
    void sortsSpecialtiesAndKeepsThemImmutable() {
        Hospital hospital = fredBrooks(2);

        assertThat(hospital.specialties()).containsExactly("cardiology", "immunology");
        assertThat(hospital.specialties()).isUnmodifiable();
    }

    @Test
    void identifierIsDerivedFromTheCodeOnly() {
        assertThat(fredBrooks(2).id()).isEqualTo(HospitalId.fromCode("fred-brooks"));
        assertThat(HospitalId.fromCode("fred-brooks")).isNotEqualTo(HospitalId.fromCode("julia-crusher"));
    }

    @Test
    void rejectsInvalidDataNamingTheHospital() {
        assertThatIllegalArgumentException().isThrownBy(() -> fredBrooks(-1)).withMessageContaining("fred-brooks");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Hospital.of("fred-brooks", " ", 51.5, -0.1, 1, Set.of("cardiology")))
                .withMessageContaining("fred-brooks");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Hospital.of("fred-brooks", "F", 51.5, -0.1, 1, Set.of()))
                .withMessageContaining("fred-brooks");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Hospital.of("fred-brooks", "F", 91, -0.1, 1, Set.of("cardiology")));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Hospital.of("fred-brooks", "F", 51.5, Double.NaN, 1, Set.of("cardiology")));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Hospital.of("Fred Brooks", "F", 51.5, -0.1, 1, Set.of("cardiology")));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Hospital.of("fred-brooks", "F", 51.5, -0.1, 1, Set.of("Cardiology")));
    }

    @Test
    void comparesProfileAndCapacitySeparately() {
        assertThat(fredBrooks(2).sameProfileAs(fredBrooks(1))).isTrue();
        assertThat(fredBrooks(2).sameCapacityAs(fredBrooks(1))).isFalse();
        assertThat(fredBrooks(2).sameProfileAs(
                Hospital.of("fred-brooks", "Hôpital Fred Brooks", 51.498, -0.1186, 2, Set.of("cardiology")))).isFalse();
    }
}
