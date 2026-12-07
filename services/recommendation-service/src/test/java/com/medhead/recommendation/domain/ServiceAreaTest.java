package com.medhead.recommendation.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;

class ServiceAreaTest {

    private final ServiceArea greaterLondon = new ServiceArea(51.28554, 51.69344, -0.511482, 0.335437);

    @Test
    void containsPointsInsideAndOnTheEdges() {
        assertThat(greaterLondon.contains(new GeoPoint(51.5072, -0.1276))).isTrue();
        assertThat(greaterLondon.contains(new GeoPoint(51.28554, -0.511482))).isTrue();
        assertThat(greaterLondon.contains(new GeoPoint(51.69344, 0.335437))).isTrue();
    }

    @Test
    void excludesPointsOutside() {
        assertThat(greaterLondon.contains(new GeoPoint(48.8566, 2.3522))).isFalse();
        assertThat(greaterLondon.contains(new GeoPoint(51.70, -0.1))).isFalse();
        assertThat(greaterLondon.contains(new GeoPoint(51.5, 0.34))).isFalse();
    }

    @Test
    void rejectsInvertedBounds() {
        assertThatIllegalArgumentException().isThrownBy(() -> new ServiceArea(52, 51, -0.5, 0.3));
        assertThatIllegalArgumentException().isThrownBy(() -> new ServiceArea(51, 52, 0.3, -0.5));
    }
}
