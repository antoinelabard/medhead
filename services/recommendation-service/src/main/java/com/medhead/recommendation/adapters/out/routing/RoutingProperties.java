package com.medhead.recommendation.adapters.out.routing;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Réglages du calcul routier (AD-8).
 *
 * @param url          adresse de {@code routing-service} ({@code MEDHEAD_RECOMMENDATION_SERVICE_ROUTING_URL})
 * @param timeout      délai maximal d'un appel OSRM ({@code MEDHEAD_RECOMMENDATION_SERVICE_ROUTING_TIMEOUT})
 * @param candidates   candidats soumis au calcul routier ({@code MEDHEAD_RECOMMENDATION_SERVICE_ROUTING_CANDIDATES})
 * @param detourFactor coefficient du repli à vol d'oiseau ({@code MEDHEAD_RECOMMENDATION_SERVICE_ROUTING_DETOUR_FACTOR})
 */
@ConfigurationProperties("medhead.recommendation-service.routing")
public record RoutingProperties(@DefaultValue("http://localhost:5000") URI url,
                                @DefaultValue("80ms") Duration timeout,
                                @DefaultValue("5") int candidates,
                                @DefaultValue("1.3") double detourFactor) {
}
