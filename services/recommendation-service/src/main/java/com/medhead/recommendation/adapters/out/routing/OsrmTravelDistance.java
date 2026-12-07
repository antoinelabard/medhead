package com.medhead.recommendation.adapters.out.routing;

import com.medhead.recommendation.application.port.TravelDistancePort;
import com.medhead.recommendation.application.port.TravelDistanceUnavailableException;
import com.medhead.recommendation.domain.GeoPoint;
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
 */
@Component
class OsrmTravelDistance implements TravelDistancePort {

    private static final Logger log = LoggerFactory.getLogger(OsrmTravelDistance.class);

    private final RestClient client;

    OsrmTravelDistance(RoutingProperties properties) {
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(properties.timeout()).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(properties.timeout());
        this.client = RestClient.builder().baseUrl(properties.url().toString()).requestFactory(requestFactory).build();
    }

    @Override
    public List<OptionalDouble> distancesMeters(GeoPoint origin, List<GeoPoint> destinations) {
        if (destinations.isEmpty()) {
            throw new IllegalArgumentException("At least one destination is required");
        }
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
            // Le message de l'exception contient l'URL, donc les coordonnées : seul son type est journalisé.
            log.warn("OSRM table request failed ({}), falling back to crow-flight distance", e.getClass().getSimpleName());
            throw new TravelDistanceUnavailableException("OSRM table request failed", e);
        }
        return parse(response, destinations.size());
    }

    private static List<OptionalDouble> parse(JsonNode response, int destinations) {
        if (response == null || !"Ok".equals(response.path("code").asString(""))) {
            String code = response == null ? "empty" : response.path("code").asString("missing");
            log.warn("OSRM table response not Ok ({}), falling back to crow-flight distance", code);
            throw new TravelDistanceUnavailableException("OSRM table response code " + code);
        }
        JsonNode row = response.path("distances").path(0);
        if (!row.isArray() || row.size() != destinations + 1) {
            log.warn("OSRM table response malformed, falling back to crow-flight distance");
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
