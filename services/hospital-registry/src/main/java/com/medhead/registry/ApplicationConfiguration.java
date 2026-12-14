package com.medhead.registry;

import com.medhead.registry.application.ImportHospitals;
import com.medhead.registry.application.ProcessBedReservation;
import com.medhead.registry.application.port.BedReservationStore;
import com.medhead.registry.application.port.HospitalStore;
import java.time.Clock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Assemble les cas d'usage, qui restent indépendants de Spring.
 */
@Configuration(proxyBeanMethods = false)
class ApplicationConfiguration {

    @Bean
    ImportHospitals importHospitals(HospitalStore hospitalStore) {
        return new ImportHospitals(hospitalStore);
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    /**
     * Décision sur les demandes de réservation ; {@code MEDHEAD_HOSPITAL_REGISTRY_BED_REPLENISH} remet la capacité
     * initiale après chaque confirmation (profils {@code test} et {@code load}, AD-18).
     */
    @Bean
    ProcessBedReservation processBedReservation(BedReservationStore bedReservationStore, Clock clock,
            @Value("${medhead.hospital-registry.reservations.bed-replenish}") boolean replenish) {
        return new ProcessBedReservation(bedReservationStore, clock, replenish);
    }
}
