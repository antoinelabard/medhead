package com.medhead.recommendation;

import com.medhead.recommendation.application.ListSpecialties;
import com.medhead.recommendation.application.RecommendHospital;
import com.medhead.recommendation.application.UpdateLocalView;
import com.medhead.recommendation.application.port.SpecialtyCatalog;
import com.medhead.recommendation.domain.LocalHospitalView;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Assemble les cas d'usage, qui restent indépendants de Spring.
 */
@Configuration(proxyBeanMethods = false)
class ApplicationConfiguration {

    @Bean
    ListSpecialties listSpecialties(SpecialtyCatalog specialtyCatalog) {
        return new ListSpecialties(specialtyCatalog);
    }

    /** Copie locale unique de l'instance, partagée par la lecture et la mise à jour. */
    @Bean
    LocalHospitalView localHospitalView() {
        return new LocalHospitalView();
    }

    @Bean
    RecommendHospital recommendHospital(LocalHospitalView localHospitalView) {
        return new RecommendHospital(localHospitalView);
    }

    @Bean
    UpdateLocalView updateLocalView(LocalHospitalView localHospitalView) {
        return new UpdateLocalView(localHospitalView);
    }
}
