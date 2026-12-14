package com.medhead.recommendation.adapters.out.routing;

import com.medhead.recommendation.application.port.TravelDistancePort;
import com.medhead.recommendation.application.port.TravelDistanceUnavailableException;
import com.medhead.recommendation.domain.GeoPoint;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import java.net.http.HttpClient;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.OptionalDouble;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

/**
 * Adaptateur sortant : distances routières par l'appel {@code table} d'OSRM ({@code routing-service}), qui renvoie
 * avec {@code annotations=distance} la longueur de l'itinéraire le plus rapide (AD-8). OSRM impose les coordonnées
 * dans le chemin : cet appel ne quitte pas le réseau {@code backend}, et ni l'URL ni les coordonnées ne sont
 * journalisées (AD-15).
 *
 * <p>Un disjoncteur entoure l'appel (AD-8) : à 50 % d'échecs sur les 10 derniers appels (5 au moins), il s'ouvre ;
 * ouvert, aucun appel n'est émis et la recommandation passe directement au vol d'oiseau. Après la durée d'ouverture,
 * deux appels d'essai décident de sa fermeture. Le préchauffage ({@link #warmUp()}) contourne le disjoncteur.
 */
@Component
class OsrmTravelDistance implements TravelDistancePort {

    private static final Logger log = LoggerFactory.getLogger(OsrmTravelDistance.class);

    /** Point de préchauffage : centre de Londres, dans l'extrait OSRM. */
    private static final GeoPoint WARM_UP_ORIGIN = new GeoPoint(51.5072, -0.1276);
    private static final GeoPoint WARM_UP_DESTINATION = new GeoPoint(51.5155, -0.0922);

    private final RestClient client;
    private final CircuitBreaker breaker;

    OsrmTravelDistance(RoutingProperties properties) {
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(properties.timeout()).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(properties.timeout());
        this.client = RestClient.builder().baseUrl(properties.url().toString()).requestFactory(requestFactory).build();
        this.breaker = CircuitBreaker.of("osrm", CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(10)
                .minimumNumberOfCalls(5)
                .failureRateThreshold(50)
                .waitDurationInOpenState(properties.breakerOpenDuration())
                .permittedNumberOfCallsInHalfOpenState(2)
                .build());
        breaker.getEventPublisher().onStateTransition(event ->
                log.warn("OSRM circuit breaker {}", event.getStateTransition()));
    }

    @Override
    public List<OptionalDouble> distancesMeters(GeoPoint origin, List<GeoPoint> destinations) {
        if (destinations.isEmpty()) {
            throw new IllegalArgumentException("At least one destination is required");
        }
        try {
            return breaker.executeSupplier(() -> table(origin, destinations));
        } catch (CallNotPermittedException e) {
            // Disjoncteur ouvert : l'ouverture est déjà journalisée, pas un avertissement par recommandation.
            throw new TravelDistanceUnavailableException("OSRM circuit breaker open", e);
        } catch (TravelDistanceUnavailableException e) {
            // Messages sans URL ni coordonnées (AD-15).
            log.warn("{}, falling back to crow-flight distance", e.getMessage());
            throw e;
        }
    }

    /**
     * Préchauffage : un appel {@code table} hors disjoncteur, pour que la première recommandation ne paie ni
     * l'établissement de la connexion ni le chargement des données d'OSRM.
     *
     * @return vrai si OSRM a répondu dans le délai
     */
    boolean warmUp() {
        try {
            table(WARM_UP_ORIGIN, List.of(WARM_UP_DESTINATION));
            return true;
        } catch (TravelDistanceUnavailableException e) {
            return false;
        }
    }

    /** État du disjoncteur, pour les tests. */
    CircuitBreaker.State breakerState() {
        return breaker.getState();
    }

    private List<OptionalDouble> table(GeoPoint origin, List<GeoPoint> destinations) {
        List<GeoPoint> points = new ArrayList<>(destinations.size() + 1);
        points.add(origin);
        points.addAll(destinations);
        String coordinates = points.stream()
                .map(p -> String.format(Locale.ROOT, "%.6f,%.6f", p.longitude(), p.latitude()))
                .collect(Collectors.joining(";"));
        JsonNode response;
        try {
            response = client.get()
                    // Coordonnées formatées (chiffres, point, signe) : chemin littéral, séparateurs OSRM non encodés.
                    .uri(uri -> uri.path("/table/v1/driving/" + coordinates)
                            .queryParam("sources", 0)
                            .queryParam("annotations", "distance")
                            .build())
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RuntimeException e) {
            // Le message de l'exception contient l'URL, donc les coordonnées : seul son type est repris.
            throw new TravelDistanceUnavailableException(
                    "OSRM table request failed (" + e.getClass().getSimpleName() + ")", e);
        }
        return parse(response, destinations.size());
    }

    private static List<OptionalDouble> parse(JsonNode response, int destinations) {
        if (response == null || !"Ok".equals(response.path("code").asString(""))) {
            String code = response == null ? "empty" : response.path("code").asString("missing");
            throw new TravelDistanceUnavailableException("OSRM table response not Ok (" + code + ")");
        }
        JsonNode row = response.path("distances").path(0);
        if (!row.isArray() || row.size() != destinations + 1) {
            throw new TravelDistanceUnavailableException("OSRM table response malformed");
        }
        List<OptionalDouble> distances = new ArrayList<>(destinations);
        for (int i = 1; i <= destinations; i++) {
            JsonNode cell = row.get(i);
            distances.add(cell == null || cell.isNull() || !cell.isNumber()
                    ? OptionalDouble.empty() : OptionalDouble.of(cell.asDouble()));
        }
        return distances;
    }
}
