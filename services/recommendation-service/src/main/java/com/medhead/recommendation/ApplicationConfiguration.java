package com.medhead.recommendation;

import com.medhead.recommendation.adapters.out.routing.RoutingProperties;
import com.medhead.recommendation.application.ListSpecialties;
import com.medhead.recommendation.application.RecommendHospital;
import com.medhead.recommendation.application.UpdateLocalView;
import com.medhead.recommendation.application.port.BedReservationPublisher;
import com.medhead.recommendation.application.port.SpecialtyCatalog;
import com.medhead.recommendation.application.port.TravelDistancePort;
import com.medhead.recommendation.domain.LocalHospitalView;
import com.medhead.recommendation.domain.ServiceArea;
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
    RecommendHospital recommendHospital(LocalHospitalView localHospitalView, TravelDistancePort travelDistancePort,
                                        SpecialtyCatalog specialtyCatalog, ServiceArea serviceArea,
                                        BedReservationPublisher bedReservationPublisher, RoutingProperties routing) {
        return new RecommendHospital(localHospitalView, travelDistancePort, specialtyCatalog, serviceArea,
                bedReservationPublisher, java.time.Clock.systemUTC(),
                new RecommendHospital.Settings(routing.candidates(), routing.detourFactor()));
    }

    @Bean
    UpdateLocalView updateLocalView(LocalHospitalView localHospitalView) {
        return new UpdateLocalView(localHospitalView);
    }
}
