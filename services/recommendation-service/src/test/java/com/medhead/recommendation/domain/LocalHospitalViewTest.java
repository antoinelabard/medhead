package com.medhead.recommendation.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class LocalHospitalViewTest {

    private static final UUID ID = UUID.randomUUID();
    private final LocalHospitalView view = new LocalHospitalView();

    private static HospitalProfile profile(long version, String name) {
        return new HospitalProfile(ID, version, name, new GeoPoint(51.5, -0.1), Set.of("cardiology"));
    }

    @Test
    void hospitalIsCandidateOnlyWithProfileAndCapacity() {
        view.applyProfile(profile(1, "A"));
        assertThat(view.candidates()).isEmpty();

        view.applyCapacity(new HospitalCapacity(ID, 1, 2));

        assertThat(view.candidates()).singleElement()
                .satisfies(c -> {
                    assertThat(c.name()).isEqualTo("A");
                    assertThat(c.availableBeds()).isEqualTo(2);
                });
    }

    @Test
    void ignoresOlderOrEqualVersionsPerTopic() {
        assertThat(view.applyProfile(profile(5, "new"))).isTrue();
        assertThat(view.applyProfile(profile(5, "same version"))).isFalse();
        assertThat(view.applyProfile(profile(4, "late"))).isFalse();
        assertThat(view.applyCapacity(new HospitalCapacity(ID, 1, 3))).isTrue();
        assertThat(view.applyCapacity(new HospitalCapacity(ID, 2, 1))).isTrue();

        assertThat(view.candidates()).singleElement().satisfies(c -> {
            assertThat(c.name()).isEqualTo("new");
            assertThat(c.availableBeds()).isEqualTo(1);
        });
    }

    @Test
    void tombstoneRemovesTheHospitalAndKeepsItsVersion() {
        view.applyProfile(profile(3, "A"));
        view.applyCapacity(new HospitalCapacity(ID, 1, 2));

        assertThat(view.removeProfile(ID)).isTrue();
        assertThat(view.candidates()).isEmpty();

        assertThat(view.applyProfile(profile(2, "older than the deletion"))).isFalse();
        assertThat(view.candidates()).isEmpty();
        assertThat(view.applyProfile(profile(4, "recreated"))).isTrue();
        assertThat(view.candidates()).extracting(CandidateHospital::name).containsExactly("recreated");

        assertThat(view.removeCapacity(ID)).isTrue();
        assertThat(view.candidates()).isEmpty();
    }

    @Test
    void tombstoneOfAnUnknownHospitalChangesNothing() {
        assertThat(view.removeProfile(UUID.randomUUID())).isFalse();
        assertThat(view.removeCapacity(UUID.randomUUID())).isFalse();
    }
}
