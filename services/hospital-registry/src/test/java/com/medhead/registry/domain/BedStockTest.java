package com.medhead.registry.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class BedStockTest {

    private static final HospitalId ID = HospitalId.fromCode("fred-brooks");

    @Test
    void reservingTakesOneBedInANewCapacityVersion() {
        assertThat(new BedStock(ID, 2, 2, 7).reserve()).contains(new BedStock(ID, 1, 2, 8));
    }

    @Test
    void noBedLeftCannotBeReserved() {
        assertThat(new BedStock(ID, 0, 2, 7).reserve()).isEmpty();
    }

    @Test
    void replenishingRestoresTheInitialCapacityInANewVersion() {
        assertThat(new BedStock(ID, 1, 2, 8).replenished()).isEqualTo(new BedStock(ID, 2, 2, 9));
    }

    @Test
    void capacityEventCarriesTheStockState() {
        assertThat(new BedStock(ID, 1, 2, 8).capacityChanged()).isEqualTo(new HospitalCapacityChanged(ID, 8, 1));
    }

    @Test
    void negativeBedsAndVersionZeroAreRefused() {
        assertThatThrownBy(() -> new BedStock(ID, -1, 2, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BedStock(ID, 1, -1, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BedStock(ID, 1, 1, 0)).isInstanceOf(IllegalArgumentException.class);
    }
}
