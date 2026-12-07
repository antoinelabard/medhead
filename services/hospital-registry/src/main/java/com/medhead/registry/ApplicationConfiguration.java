package com.medhead.registry;

import com.medhead.registry.application.ImportHospitals;
import com.medhead.registry.application.port.HospitalStore;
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
}
