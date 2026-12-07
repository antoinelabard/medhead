package com.medhead.recommendation.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Test;

class GeoPointTest {

    @Test
    void measuresGreatCircleDistanceInMeters() {
        GeoPoint fredBrooks = new GeoPoint(51.4980, -0.1186);
        GeoPoint juliaCrusher = new GeoPoint(51.5246, -0.1340);

        // Valeur de référence calculée indépendamment (haversine, rayon moyen 6 371 008,8 m) : ≈ 3 144 m.
        assertThat(fredBrooks.distanceMetersTo(juliaCrusher)).isCloseTo(3144, within(2.0));
        assertThat(fredBrooks.distanceMetersTo(fredBrooks)).isZero();
        assertThat(fredBrooks.distanceMetersTo(juliaCrusher)).isEqualTo(juliaCrusher.distanceMetersTo(fredBrooks));
    }

    @Test
    void rejectsCoordinatesOutOfRange() {
        assertThatIllegalArgumentException().isThrownBy(() -> new GeoPoint(90.1, 0));
        assertThatIllegalArgumentException().isThrownBy(() -> new GeoPoint(0, -180.1));
        assertThatIllegalArgumentException().isThrownBy(() -> new GeoPoint(Double.NaN, 0));
    }
}
