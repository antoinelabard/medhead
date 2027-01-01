package com.medhead.recommendation.adapters.out.routing;

import com.medhead.recommendation.application.port.TravelDistancePort;
import com.medhead.recommendation.application.port.TravelDistanceUnavailableException;
import com.medhead.recommendation.domain.GeoPoint;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;

/**
 * Adaptateur sortant : distances routières par l'appel {@code table} d'OSRM ({@code routing-service}), qui renvoie
 * avec {@code annotations=distance} la longueur de l'itinéraire le plus rapide (AD-8). OSRM impose les coordonnées
 * dans le chemin : cet appel ne quitte pas le réseau {@code backend}, et ni l'URL ni les coordonnées ne sont
 * journalisées (AD-15).
 *
 * <p>Un disjoncteur entoure l'appel (AD-8) : à 50 % d'échecs sur les 10 derniers appels (5 au moins), il s'ouvre ;
 * ouvert, aucun appel n'est émis et la recommandation passe directement au vol d'oiseau. Après la durée d'ouverture,
 * deux appels d'essai décident de sa fermeture. Le préchauffage ({@link #warmUp(GeoPoint, List)}) contourne le
 * disjoncteur.
 *
 * <p>Chaque appel alimente l'histogramme {@code medhead_routing_osrm_calls_seconds} (étiquettes {@code service} et
 * {@code outcome}, aucune coordonnée, AD-15), dont le seuil au délai OSRM est réglé dans {@code application.yml} :
 * {@code ok} pour une réponse exploitée, {@code timeout} pour un délai dépassé (connexion, en-têtes ou corps),
 * {@code error} pour tout autre échec,
 * {@code rejected} pour un appel refusé par le disjoncteur ouvert, compté avec une durée nulle puisqu'aucune requête
 * n'est émise. Les appels du préchauffage y figurent aussi.
 */
@Component
class OsrmTravelDistance implements TravelDistancePort {

    private static final Logger log = LoggerFactory.getLogger(OsrmTravelDistance.class);

    static final String CALLS = "medhead.routing.osrm.calls";

    /** Issue d'un appel à OSRM, valeur de l'étiquette {@code outcome}. */
    enum Outcome {
        OK, TIMEOUT, ERROR, REJECTED;

        String tag() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    private final RestClient client;
    private final CircuitBreaker breaker;
    private final long timeoutNanos;
    private final Map<Outcome, Timer> calls = new EnumMap<>(Outcome.class);

    OsrmTravelDistance(RoutingProperties properties, MeterRegistry meterRegistry) {
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(properties.timeout()).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(properties.timeout());
        this.timeoutNanos = properties.timeout().toNanos();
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
        // Séries déclarées d'avance : chaque issue existe à zéro dès le démarrage, pour les panneaux Grafana.
        for (Outcome outcome : Outcome.values()) {
            calls.put(outcome, Timer.builder(CALLS)
                    .description("Appels table à OSRM, par issue")
                    .tag("service", "recommendation-service")
                    .tag("outcome", outcome.tag())
                    .register(meterRegistry));
        }
    }

    @Override
    public List<OptionalDouble> distancesMeters(GeoPoint origin, List<GeoPoint> destinations) {
        if (destinations.isEmpty()) {
            throw new IllegalArgumentException("At least one destination is required");
        }
        try {
            return breaker.executeSupplier(() -> table(origin, destinations));
        } catch (CallNotPermittedException e) {
            calls.get(Outcome.REJECTED).record(Duration.ZERO);
            // Disjoncteur ouvert : l'ouverture est déjà journalisée, pas un avertissement par recommandation.
            throw new TravelDistanceUnavailableException("OSRM circuit breaker open", e);
        } catch (TravelDistanceUnavailableException e) {
            // Messages sans URL ni coordonnées (AD-15).
            log.warn("{}, falling back to crow-flight distance", e.getMessage());
            throw e;
        }
    }

    /**
     * Préchauffage d'une zone ({@link OsrmWarmUp}) : un appel {@code table} hors disjoncteur, au délai réel, pour que
     * la première recommandation de la zone ne paie ni l'établissement de la connexion ni le premier calcul.
     *
     * @throws TravelDistanceUnavailableException si OSRM n'a pas répondu dans le délai, message sans coordonnées
     */
    void warmUp(GeoPoint origin, List<GeoPoint> destinations) {
        table(origin, destinations);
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
        long start = System.nanoTime();
        Outcome outcome = Outcome.ERROR;
        try {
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
                if (isTimeout(e, System.nanoTime() - start)) {
                    outcome = Outcome.TIMEOUT;
                }
                // Le message de l'exception contient l'URL, donc les coordonnées : seul son type est repris.
                throw new TravelDistanceUnavailableException(
                        "OSRM table request failed (" + e.getClass().getSimpleName() + ")", e);
            }
            List<OptionalDouble> distances = parse(response, destinations.size());
            outcome = Outcome.OK;
            return distances;
        } finally {
            calls.get(outcome).record(System.nanoTime() - start, TimeUnit.NANOSECONDS);
        }
    }

    /**
     * Délai dépassé : délai de connexion ou d'en-têtes du client HTTP du JDK, quelle que soit l'exception qui
     * l'enveloppe, ou échec de lecture survenu après le délai. Le délai de lecture du corps coupe le flux sans
     * {@link HttpTimeoutException} (simple erreur de lecture, enveloppée en {@code RestClientException}) : seule la
     * durée écoulée le distingue d'une erreur. Une réponse d'erreur HTTP reçue ({@link RestClientResponseException})
     * reste une erreur, quelle que soit sa durée.
     */
    private boolean isTimeout(Throwable e, long elapsedNanos) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof HttpTimeoutException) {
                return true;
            }
            if (cause instanceof RestClientResponseException) {
                return false;
            }
        }
        return elapsedNanos >= timeoutNanos;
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
