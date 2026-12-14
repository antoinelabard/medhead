package com.medhead.registry.adapters.in.kafka;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

/**
 * Gestion d'erreurs du consommateur de réservations : une demande dont le traitement échoue (base indisponible,
 * conflits répétés) est retentée toutes les secondes, sans limite, avant toute demande suivante de sa partition.
 * Aucune demande n'est perdue ; les messages illisibles sont écartés avant, par le consommateur.
 */
@Configuration(proxyBeanMethods = false)
class ReservationConsumerConfiguration {

    @Bean
    CommonErrorHandler reservationErrorHandler() {
        return new DefaultErrorHandler(new FixedBackOff(1000L, FixedBackOff.UNLIMITED_ATTEMPTS));
    }
}
