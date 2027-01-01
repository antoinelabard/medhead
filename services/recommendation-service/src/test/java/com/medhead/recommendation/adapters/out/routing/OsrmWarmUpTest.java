package com.medhead.recommendation.adapters.out.routing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.medhead.recommendation.domain.GeoPoint;
import com.medhead.recommendation.domain.ServiceArea;
import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * Préchauffage d'OSRM sur toute l'emprise, contre un faux serveur qui note l'origine de chaque appel {@code table} :
 * grille couverte, zone lente puis réessai en tâche de fond, disjoncteur contourné, interruption.
 */
@ExtendWith(OutputCaptureExtension.class)
class OsrmWarmUpTest {

    /** Emprise de contracts/fixtures/bbox.json. */
    private static final ServiceArea AREA = new ServiceArea(51.28554, 51.69344, -0.511482, 0.335437);
    private static final Duration TIMEOUT = Duration.ofMillis(300);
    private static final Duration RETRY = Duration.ofMillis(200);

    /** Appels reçus : coordonnées du chemin, origine en premier. */
    private final List<List<String>> requests = Collections.synchronizedList(new ArrayList<>());
    private final AtomicBoolean healthy = new AtomicBoolean(true);
    /** Origine (« lon,lat ») d'une zone qui répond après le délai ; null si aucune. */
    private final AtomicReference<String> slowOrigin = new AtomicReference<>();
    private final AtomicBoolean allSlow = new AtomicBoolean(false);
    private HttpServer server;
    private OsrmTravelDistance adapter;
    private OsrmWarmUp warmUp;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            List<String> points = List.of(path.substring(path.lastIndexOf('/') + 1).split(";"));
            requests.add(points);
            if (allSlow.get() || points.getFirst().equals(slowOrigin.get())) {
                sleep(TIMEOUT.multipliedBy(3));
            }
            String row = IntStream.range(0, points.size()).mapToObj(i -> i == 0 ? "0" : "1000")
                    .collect(Collectors.joining(","));
            byte[] bytes = (healthy.get() ? "{\"code\":\"Ok\",\"distances\":[[" + row + "]]}" : "{\"code\":\"Error\"}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            try {
                exchange.sendResponseHeaders(healthy.get() ? 200 : 500, bytes.length);
                exchange.getResponseBody().write(bytes);
            } catch (IOException e) {
                // Client parti après son délai.
            }
            exchange.close();
        });
        server.start();
        adapter = new OsrmTravelDistance(new RoutingProperties(
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()), TIMEOUT, 5, 1.3,
                Duration.ofSeconds(5)), new SimpleMeterRegistry());
        warmUp = new OsrmWarmUp(adapter, AREA, RETRY);
    }

    @AfterEach
    void stop() throws InterruptedException {
        warmUp.destroy();
        server.stop(0);
    }

    @Test
    void oneAttemptCallsEachZoneOfTheSixBySixGridTowardsItsNeighboursThenNeverAgain() {
        warmUp.start();

        await().atMost(Duration.ofSeconds(10)).until(warmUp::isWarm);
        await().during(Duration.ofMillis(600)).atMost(Duration.ofSeconds(2)).until(() -> requests.size() == 36);

        List<GeoPoint> origins = requests.stream().map(points -> point(points.getFirst())).toList();
        Set<String> expected = OsrmWarmUp.zones(AREA).stream().map(z -> coordinates(z.center()))
                .collect(Collectors.toSet());
        assertThat(requests).extracting(List::getFirst).containsExactlyInAnyOrderElementsOf(expected);
        assertThat(origins).allMatch(AREA::contains);
        // Grille de 6 × 6 : 4 coins à 3 voisines, 16 bords à 5, 16 zones intérieures à 8.
        assertThat(requests.stream().collect(Collectors.groupingBy(p -> p.size() - 1, Collectors.counting())))
                .containsOnly(java.util.Map.entry(3, 4L), java.util.Map.entry(5, 16L), java.util.Map.entry(8, 16L));
        // Les voisines sont les centres des zones adjacentes.
        assertThat(requests).allSatisfy(points -> assertThat(expected).containsAll(points.subList(1, points.size())));
    }

    @Test
    void aZoneTooSlowFailsTheAttemptThenTheBackgroundRetrySucceeds(CapturedOutput output) {
        GeoPoint slow = OsrmWarmUp.zones(AREA).get(20).center();
        slowOrigin.set(coordinates(slow));
        warmUp.start();

        await().atMost(Duration.ofSeconds(10)).until(() -> output.toString().contains("OSRM not warmed up"));
        assertThat(warmUp.isWarm()).isFalse();
        assertThat(output).contains("1/36 zones without a response in time");

        slowOrigin.set(null);
        await().atMost(Duration.ofSeconds(10)).until(warmUp::isWarm);
        assertThat(requests.size()).isGreaterThanOrEqualTo(72);
        // Ni URL ni coordonnées dans les journaux (AD-15).
        assertThat(output).doesNotContain(String.format(Locale.ROOT, "%.4f", slow.latitude()))
                .doesNotContain(String.format(Locale.ROOT, "%.4f", slow.longitude())).doesNotContain("/table/v1");
    }

    @Test
    void warmUpBypassesTheBreakerAndRetriesUntilOsrmAnswers(CapturedOutput output) {
        healthy.set(false);
        warmUp.start();

        await().atMost(Duration.ofSeconds(10)).until(() -> requests.size() >= 72);
        assertThat(warmUp.isWarm()).isFalse();
        assertThat(adapter.breakerState()).isEqualTo(CircuitBreaker.State.CLOSED);
        // Avertissement du préchauffage, sans faux « repli » : aucune recommandation n'est en jeu.
        assertThat(output).contains("OSRM not warmed up").doesNotContain("falling back to crow-flight");

        healthy.set(true);
        await().atMost(Duration.ofSeconds(10)).until(warmUp::isWarm);
    }

    @Test
    void interruptionStopsTheWarmUpCleanly() throws InterruptedException {
        allSlow.set(true);
        warmUp.start();
        await().atMost(Duration.ofSeconds(5)).until(() -> !requests.isEmpty());

        long start = System.nanoTime();
        warmUp.destroy();

        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(2));
        // Fil de ce préchauffage seulement : d'autres contextes Spring du même fork ont leur propre « warm-up-OSRM ».
        assertThat(warmUp.finished()).isTrue();
        int after = requests.size();
        allSlow.set(false);
        await().during(Duration.ofMillis(800)).atMost(Duration.ofSeconds(2)).until(() -> requests.size() == after);
        assertThat(warmUp.isWarm()).isFalse();
    }

    private static String coordinates(GeoPoint p) {
        return String.format(Locale.ROOT, "%.6f,%.6f", p.longitude(), p.latitude());
    }

    private static GeoPoint point(String coordinates) {
        String[] lonLat = coordinates.split(",");
        return new GeoPoint(Double.parseDouble(lonLat[1]), Double.parseDouble(lonLat[0]));
    }

    private static void sleep(Duration duration) {
        try {
            Thread.sleep(duration);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
