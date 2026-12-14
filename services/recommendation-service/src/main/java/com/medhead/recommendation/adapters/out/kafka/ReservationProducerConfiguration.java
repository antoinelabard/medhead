package com.medhead.recommendation.adapters.out.kafka;

import org.apache.kafka.clients.producer.ProducerConfig;
import org.springframework.boot.kafka.autoconfigure.DefaultKafkaProducerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Aligne le blocage maximal du producteur ({@code max.block.ms}, 60 s par défaut) sur le délai de publication : un
 * envoi ne bloque jamais la recommandation plus longtemps, même sans métadonnées ou tampon plein (AD-5).
 */
@Configuration(proxyBeanMethods = false)
class ReservationProducerConfiguration {

    @Bean
    DefaultKafkaProducerFactoryCustomizer reservationMaxBlock(ReservationProperties properties) {
        return factory -> factory.updateConfigs(java.util.Map.of(ProducerConfig.MAX_BLOCK_MS_CONFIG,
                properties.publishTimeout().toMillis()));
    }
}
