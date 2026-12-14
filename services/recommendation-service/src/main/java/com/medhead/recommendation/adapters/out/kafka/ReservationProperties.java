package com.medhead.recommendation.adapters.out.kafka;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Publication des demandes de réservation (AD-5).
 *
 * @param publishTimeout délai maximal d'un envoi, accusé compris ({@code MEDHEAD_RECOMMENDATION_SERVICE_PUBLISH_TIMEOUT})
 */
@ConfigurationProperties("medhead.recommendation-service.reservation")
public record ReservationProperties(@DefaultValue("50ms") Duration publishTimeout) {

    /** Un délai nul ou négatif ferait répondre « non demandée » à chaque recommandation : refusé au démarrage. */
    public ReservationProperties {
        if (publishTimeout == null || publishTimeout.isZero() || publishTimeout.isNegative()) {
            throw new IllegalArgumentException(
                    "medhead.recommendation-service.reservation.publish-timeout must be positive");
        }
    }
}
