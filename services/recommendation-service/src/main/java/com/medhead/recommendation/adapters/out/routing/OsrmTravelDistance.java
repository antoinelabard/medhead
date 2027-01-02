package com.medhead.recommendation.adapters.out.routing;

import com.medhead.recommendation.application.port.TravelDistancePort;
import com.medhead.recommendation.application.port.TravelDistanceUnavailableException;
import com.medhead.recommendation.domain.GeoPoint;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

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
 * <p>Client HTTP du JDK en HTTP/1.1 explicite (aucune tentative h2c vers {@code osrm-routed}), connexions
 * réutilisées d'un appel à l'autre (un appel annulé à l'échéance ferme la sienne). Le délai OSRM borne l'appel
 * entier, attente d'une place, connexion, en-têtes et corps compris : au-delà, l'échange est annulé et l'appel compte
 * comme un délai dépassé. Le client ne compte donc pas deux ou trois délais à la suite (connexion, en-têtes, lecture
 * du corps).
 *
 * <p>Chaque appel alimente l'histogramme {@code medhead_routing_osrm_calls_seconds} (étiquettes {@code service} et
 * {@code outcome}, aucune coordonnée, AD-15), dont le seuil au délai OSRM est réglé dans {@code application.yml} :
 * {@code ok} pour une réponse exploitée, {@code timeout} pour un délai dépassé (appel entier),
 * {@code error} pour tout autre échec,
 * {@code rejected} pour un appel refusé par le disjoncteur ouvert, compté avec une durée nulle puisqu'aucune requête
 * n'est émise. Les appels du préchauffage y figurent aussi.
 */
@Component
class OsrmTravelDistance implements TravelDistancePort, AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(OsrmTravelDistance.class);

    static final String CALLS = "medhead.routing.osrm.calls";

    /** Issue d'un appel à OSRM, valeur de l'étiquette {@code outcome}. */
    enum Outcome {
        OK, TIMEOUT, ERROR, REJECTED;

        String tag() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    private static final JsonMapper JSON = JsonMapper.builder().build();
    /**
     * Appels en cours au plus vers {@code osrm-routed} : au-delà, l'appel attend une place dans la limite de son délai,
     * puis compte comme un délai dépassé. La place d'un appel annulé à l'échéance est rendue aussitôt, alors que le
     * client du JDK ferme encore sa connexion : le nombre de connexions ouvertes peut donc dépasser brièvement cette
     * borne quand des délais expirent en rafale.
     */
    static final int MAX_CONCURRENT_CALLS = 32;

    private final HttpClient client;
    private final String baseUrl;
    private final Duration timeout;
    private final Semaphore slots = new Semaphore(MAX_CONCURRENT_CALLS);
    private final CircuitBreaker breaker;
    private final Map<Outcome, Timer> calls = new EnumMap<>(Outcome.class);

    OsrmTravelDistance(RoutingProperties properties, MeterRegistry meterRegistry) {
        // Délai de connexion égal au délai OSRM : jamais atteint avant l'échéance de l'appel entier, qui le contient.
        this.client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(properties.timeout())
                .build();
        String url = properties.url().toString();
        this.baseUrl = url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
        this.timeout = properties.timeout();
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

    /** Arrêt du contexte : le client HTTP libère son sélecteur et ses fils, sans attendre les échanges en cours. */
    @Override
    public void close() {
        client.shutdownNow();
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
        // Coordonnées formatées (chiffres, point, signe) : chemin littéral, séparateurs OSRM non encodés.
        HttpRequest request = HttpRequest.newBuilder(
                        URI.create(baseUrl + "/table/v1/driving/" + coordinates + "?sources=0&annotations=distance"))
                .GET()
                .build();
        long start = System.nanoTime();
        Outcome outcome = Outcome.ERROR;
        try {
            HttpResponse<byte[]> response = send(request, start);
            if (response.statusCode() >= 400) {
                // Réponse d'erreur d'OSRM (NoSegment en 400, par exemple) : code repris, ni URL ni corps.
                throw new TravelDistanceUnavailableException(
                        "OSRM table request failed (HTTP " + response.statusCode() + ")");
            }
            JsonNode body;
            try {
                body = JSON.readTree(response.body());
            } catch (JacksonException e) {
                throw new TravelDistanceUnavailableException("OSRM table response malformed", e);
            }
            List<OptionalDouble> distances = parse(body, destinations.size());
            outcome = Outcome.OK;
            return distances;
        } catch (OsrmTimeoutException e) {
            outcome = Outcome.TIMEOUT;
            throw e;
        } finally {
            calls.get(outcome).record(System.nanoTime() - start, TimeUnit.NANOSECONDS);
        }
    }

    /**
     * Émet l'appel et attend la réponse complète jusqu'à l'échéance {@code start} + délai OSRM, attente d'une place
     * ({@link #MAX_CONCURRENT_CALLS}), connexion, en-têtes et corps compris. À l'échéance, l'échange est annulé
     * (connexion fermée par le client du JDK).
     *
     * @throws OsrmTimeoutException échéance atteinte, ou délai de connexion du client du JDK
     * @throws TravelDistanceUnavailableException tout autre échec, message sans URL ni coordonnées (AD-15)
     */
    private HttpResponse<byte[]> send(HttpRequest request, long start) {
        try {
            if (!slots.tryAcquire(remaining(start), TimeUnit.NANOSECONDS)) {
                throw new OsrmTimeoutException(new TimeoutException());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new TravelDistanceUnavailableException("OSRM table request interrupted", e);
        }
        if (remaining(start) == 0) {
            // Place obtenue à l'échéance : aucune requête émise sans temps pour recevoir la réponse.
            slots.release();
            throw new OsrmTimeoutException(new TimeoutException());
        }
        CompletableFuture<HttpResponse<byte[]>> exchange;
        try {
            exchange = client.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray());
        } catch (RuntimeException e) {
            slots.release();
            throw new TravelDistanceUnavailableException(
                    "OSRM table request failed (" + e.getClass().getSimpleName() + ")", e);
        }
        // Place rendue à la fin de l'échange, réponse, échec ou annulation.
        exchange.whenComplete((response, failure) -> slots.release());
        try {
            return exchange.get(remaining(start), TimeUnit.NANOSECONDS);
        } catch (TimeoutException e) {
            exchange.cancel(true);
            throw new OsrmTimeoutException(e);
        } catch (InterruptedException e) {
            exchange.cancel(true);
            Thread.currentThread().interrupt();
            throw new TravelDistanceUnavailableException("OSRM table request interrupted", e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            if (cause instanceof HttpTimeoutException) {
                throw new OsrmTimeoutException(cause);
            }
            // Le message de l'exception peut contenir l'URL, donc les coordonnées : seul son type est repris.
            throw new TravelDistanceUnavailableException(
                    "OSRM table request failed (" + cause.getClass().getSimpleName() + ")", cause);
        }
    }

    private long remaining(long start) {
        return Math.max(timeout.toNanos() - (System.nanoTime() - start), 0);
    }

    /** Délai OSRM dépassé sur l'appel entier : issue {@code timeout}. */
    private static final class OsrmTimeoutException extends TravelDistanceUnavailableException {
        OsrmTimeoutException(Throwable cause) {
            super("OSRM table request failed (" + cause.getClass().getSimpleName() + ")", cause);
        }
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
