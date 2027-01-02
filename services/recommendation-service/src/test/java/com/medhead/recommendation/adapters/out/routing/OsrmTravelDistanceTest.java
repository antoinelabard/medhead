package com.medhead.recommendation.adapters.out.routing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.medhead.recommendation.application.port.TravelDistanceUnavailableException;
import com.medhead.recommendation.domain.GeoPoint;
import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.OptionalDouble;
import java.util.ArrayList;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * Adaptateur OSRM contre un faux serveur HTTP : requête émise, réponses valides, injoignables, en erreur ou lentes,
 * délai unique sur l'appel entier, HTTP/1.1 et connexions réutilisées et bornées, histogramme des appels par issue.
 */
@ExtendWith(OutputCaptureExtension.class)
class OsrmTravelDistanceTest {

    private static final GeoPoint ORIGIN = new GeoPoint(51.5040, 0.1160);
    private static final List<GeoPoint> DESTINATIONS = List.of(new GeoPoint(51.5160, 0.0700),
            new GeoPoint(51.4890, 0.0590));

    private final AtomicReference<String> lastRequest = new AtomicReference<>();
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    private OsrmTravelDistance adapter(int status, String body, Duration delay) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            lastRequest.set(exchange.getRequestURI().toString());
            try {
                Thread.sleep(delay);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        return new OsrmTravelDistance(new RoutingProperties(
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()), Duration.ofMillis(300), 5, 1.3,
                Duration.ofSeconds(5)), meters);
    }

    @Test
    void sendsOneTableRequestFromTheOriginAndReadsDistances() throws IOException {
        List<OptionalDouble> distances = adapter(200, """
                {"code":"Ok","distances":[[0,9996.6,6756]]}""", Duration.ZERO).distancesMeters(ORIGIN, DESTINATIONS);

        assertThat(distances).containsExactly(OptionalDouble.of(9996.6), OptionalDouble.of(6756));
        assertThat(lastRequest.get()).isEqualTo(
                "/table/v1/driving/0.116000,51.504000;0.070000,51.516000;0.059000,51.489000"
                        + "?sources=0&annotations=distance");
    }

    @Test
    void unreachableDestinationIsEmpty() throws IOException {
        assertThat(adapter(200, """
                {"code":"Ok","distances":[[0,null,6756]]}""", Duration.ZERO).distancesMeters(ORIGIN, DESTINATIONS))
                .containsExactly(OptionalDouble.empty(), OptionalDouble.of(6756));
    }

    @Test
    void errorCodesMalformedResponsesAndTimeoutsAreUnavailableWithoutLoggingCoordinates(CapturedOutput output)
            throws IOException {
        assertThatThrownBy(() -> adapter(400, """
                {"code":"NoSegment","message":"Could not find a matching segment"}""", Duration.ZERO)
                .distancesMeters(ORIGIN, DESTINATIONS)).isInstanceOf(TravelDistanceUnavailableException.class);
        stopServer();
        assertThatThrownBy(() -> adapter(200, """
                {"code":"NoTable"}""", Duration.ZERO).distancesMeters(ORIGIN, DESTINATIONS))
                .isInstanceOf(TravelDistanceUnavailableException.class);
        stopServer();
        assertThatThrownBy(() -> adapter(200, """
                {"code":"Ok","distances":[[0,1]]}""", Duration.ZERO).distancesMeters(ORIGIN, DESTINATIONS))
                .isInstanceOf(TravelDistanceUnavailableException.class);
        stopServer();
        assertThatThrownBy(() -> adapter(200, """
                {"code":"Ok","distances":[[0,1,2]]}""", Duration.ofMillis(1_500)).distancesMeters(ORIGIN, DESTINATIONS))
                .isInstanceOf(TravelDistanceUnavailableException.class);

        assertThat(output).contains("falling back to crow-flight distance")
                .doesNotContain("51.504").doesNotContain("0.116").doesNotContain("51.516");
    }

    private Timer calls(String outcome) {
        return meters.get(OsrmTravelDistance.CALLS)
                .tag("service", "recommendation-service").tag("outcome", outcome).timer();
    }

    @Test
    void aSuccessfulCallIsTimedAsOk() throws IOException {
        adapter(200, """
                {"code":"Ok","distances":[[0,9996.6,6756]]}""", Duration.ofMillis(30)).distancesMeters(ORIGIN, DESTINATIONS);

        assertThat(calls("ok").count()).isEqualTo(1);
        assertThat(calls("ok").totalTime(TimeUnit.MILLISECONDS)).isGreaterThanOrEqualTo(30);
        assertThat(calls("timeout").count()).isZero();
        assertThat(calls("error").count()).isZero();
        assertThat(calls("rejected").count()).isZero();
    }

    @Test
    void aSlowResponseIsTimedAsTimeoutAndAnErrorResponseAsError() throws IOException {
        assertThatThrownBy(() -> adapter(200, """
                {"code":"Ok","distances":[[0,1,2]]}""", Duration.ofMillis(1_500)).distancesMeters(ORIGIN, DESTINATIONS))
                .isInstanceOf(TravelDistanceUnavailableException.class);
        stopServer();
        assertThatThrownBy(() -> adapter(500, """
                {"code":"Error"}""", Duration.ZERO).distancesMeters(ORIGIN, DESTINATIONS))
                .isInstanceOf(TravelDistanceUnavailableException.class);
        stopServer();
        assertThatThrownBy(() -> adapter(200, """
                {"code":"NoTable"}""", Duration.ZERO).distancesMeters(ORIGIN, DESTINATIONS))
                .isInstanceOf(TravelDistanceUnavailableException.class);

        assertThat(calls("timeout").count()).isEqualTo(1);
        assertThat(calls("error").count()).isEqualTo(2);
        assertThat(calls("ok").count()).isZero();
    }

    @Test
    void aBodyArrivingAfterTheDeadlineIsTimedAsTimeout() throws IOException {
        // En-têtes tout de suite, corps après le délai : l'échange est annulé à l'échéance unique de l'appel.
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, 0);
            exchange.getResponseBody().flush();
            try {
                Thread.sleep(1_500);
                exchange.getResponseBody().write("{\"code\":\"Ok\",\"distances\":[[0,1,2]]}".getBytes(StandardCharsets.UTF_8));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (IOException e) {
                // Client parti après son délai.
            }
            exchange.close();
        });
        server.start();
        OsrmTravelDistance adapter = new OsrmTravelDistance(new RoutingProperties(
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()), Duration.ofMillis(300), 5, 1.3,
                Duration.ofSeconds(5)), meters);

        long start = System.nanoTime();

        assertThatThrownBy(() -> adapter.distancesMeters(ORIGIN, DESTINATIONS))
                .isInstanceOf(TravelDistanceUnavailableException.class);

        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofMillis(450));
        assertThat(calls("timeout").count()).isEqualTo(1);
        assertThat(calls("error").count()).isZero();
    }

    @Test
    void aCallRefusedByTheOpenBreakerIsCountedAsRejectedWithoutLatency() throws IOException {
        OsrmTravelDistance adapter = adapter(500, """
                {"code":"Error"}""", Duration.ofMillis(20));
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> adapter.distancesMeters(ORIGIN, DESTINATIONS))
                    .isInstanceOf(TravelDistanceUnavailableException.class);
        }
        assertThat(adapter.breakerState()).isEqualTo(CircuitBreaker.State.OPEN);

        assertThatThrownBy(() -> adapter.distancesMeters(ORIGIN, DESTINATIONS))
                .isInstanceOf(TravelDistanceUnavailableException.class);

        assertThat(calls("error").count()).isEqualTo(5);
        assertThat(calls("rejected").count()).isEqualTo(1);
        assertThat(calls("rejected").totalTime(TimeUnit.NANOSECONDS)).isZero();
    }

    @Test
    void aSlowCallIsAbandonedAtTheTimeoutNotAtTwiceIt() throws IOException {
        // En-têtes juste avant le délai, corps bien après : un client à délais par phase (en-têtes, puis lecture du
        // corps) attendrait 250 + 300 ms ; le délai unique coupe l'appel entier à 300 ms.
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try {
                Thread.sleep(250);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, 0);
                exchange.getResponseBody().flush();
                Thread.sleep(1_500);
                exchange.getResponseBody().write("{\"code\":\"Ok\",\"distances\":[[0,1,2]]}".getBytes(StandardCharsets.UTF_8));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (IOException e) {
                // Client parti à l'échéance.
            }
            exchange.close();
        });
        server.start();
        OsrmTravelDistance adapter = new OsrmTravelDistance(new RoutingProperties(
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()), Duration.ofMillis(300), 5, 1.3,
                Duration.ofSeconds(5)), meters);
        long start = System.nanoTime();

        assertThatThrownBy(() -> adapter.distancesMeters(ORIGIN, DESTINATIONS))
                .isInstanceOf(TravelDistanceUnavailableException.class);

        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofMillis(450));
        assertThat(calls("timeout").count()).isEqualTo(1);
    }

    @Test
    void slotsComeBackAfterMoreTimeoutsThanSlots() throws Exception {
        // Plus d'appels annulés à l'échéance que de places : aucune place ne doit fuir, l'appel suivant aboutit.
        AtomicInteger slowCalls = new AtomicInteger(OsrmTravelDistance.MAX_CONCURRENT_CALLS + 1);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 64);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/", exchange -> {
            try {
                if (slowCalls.getAndDecrement() > 0) {
                    Thread.sleep(1_000);
                }
                byte[] bytes = "{\"code\":\"Ok\",\"distances\":[[0,1,2]]}".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (IOException e) {
                // Client parti à l'échéance.
            }
            exchange.close();
        });
        server.start();
        OsrmTravelDistance adapter = new OsrmTravelDistance(new RoutingProperties(
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()), Duration.ofMillis(100), 5, 1.3,
                Duration.ofSeconds(5)), meters);

        // Préchauffage : hors disjoncteur, qui s'ouvrirait sinon après cinq délais dépassés.
        for (int i = 0; i <= OsrmTravelDistance.MAX_CONCURRENT_CALLS; i++) {
            assertThatThrownBy(() -> adapter.warmUp(ORIGIN, DESTINATIONS))
                    .isInstanceOf(TravelDistanceUnavailableException.class);
        }

        assertThat(adapter.distancesMeters(ORIGIN, DESTINATIONS)).hasSize(2);
        assertThat(calls("timeout").count()).isEqualTo(OsrmTravelDistance.MAX_CONCURRENT_CALLS + 1);
        assertThat(calls("ok").count()).isEqualTo(1);
    }

    @Test
    void aNonJsonBodyIsAnErrorNotAnEscapedException(CapturedOutput output) throws IOException {
        assertThatThrownBy(() -> adapter(200, "<html>oops</html>", Duration.ZERO).distancesMeters(ORIGIN, DESTINATIONS))
                .isInstanceOf(TravelDistanceUnavailableException.class);

        assertThat(calls("error").count()).isEqualTo(1);
        assertThat(output).doesNotContain("51.504").doesNotContain("0.116");
    }

    @Test
    void callsUseHttp11WithoutH2cUpgradeOnOneReusedConnection() throws IOException {
        Set<Integer> clientPorts = ConcurrentHashMap.newKeySet();
        AtomicReference<String> protocol = new AtomicReference<>();
        AtomicReference<String> upgrade = new AtomicReference<>("absent");
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            clientPorts.add(exchange.getRemoteAddress().getPort());
            protocol.set(exchange.getProtocol());
            if (exchange.getRequestHeaders().containsKey("Upgrade")) {
                upgrade.set(exchange.getRequestHeaders().getFirst("Upgrade"));
            }
            byte[] bytes = "{\"code\":\"Ok\",\"distances\":[[0,1,2]]}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        OsrmTravelDistance adapter = new OsrmTravelDistance(new RoutingProperties(
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()), Duration.ofMillis(300), 5, 1.3,
                Duration.ofSeconds(5)), meters);

        for (int i = 0; i < 5; i++) {
            adapter.distancesMeters(ORIGIN, DESTINATIONS);
        }

        assertThat(protocol.get()).isEqualTo("HTTP/1.1");
        assertThat(upgrade.get()).isEqualTo("absent");
        assertThat(clientPorts).hasSize(1);
    }

    @Test
    void simultaneousCallsAreBoundedAndTheSurplusWaitsForAConnection() throws Exception {
        int callCount = OsrmTravelDistance.MAX_CONCURRENT_CALLS + 8;
        AtomicInteger inFlight = new AtomicInteger();
        AtomicInteger maxInFlight = new AtomicInteger();
        Set<Integer> clientPorts = ConcurrentHashMap.newKeySet();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), callCount);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/", exchange -> {
            clientPorts.add(exchange.getRemoteAddress().getPort());
            maxInFlight.accumulateAndGet(inFlight.incrementAndGet(), Math::max);
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            // Décompté avant la réponse : le client ne libère sa place qu'après l'avoir reçue.
            inFlight.decrementAndGet();
            byte[] bytes = "{\"code\":\"Ok\",\"distances\":[[0,1,2]]}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        OsrmTravelDistance adapter = new OsrmTravelDistance(new RoutingProperties(
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()), Duration.ofSeconds(3), 5, 1.3,
                Duration.ofSeconds(5)), meters);

        long start = System.nanoTime();
        try (ExecutorService callers = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<List<OptionalDouble>>> results = new ArrayList<>();
            for (int i = 0; i < callCount; i++) {
                results.add(callers.submit(() -> adapter.distancesMeters(ORIGIN, DESTINATIONS)));
            }
            for (Future<List<OptionalDouble>> result : results) {
                assertThat(result.get()).hasSize(2);
            }
        }

        // Borne atteinte, jamais dépassée, et le surplus a attendu une seconde vague (2 × 500 ms).
        assertThat(maxInFlight.get()).isEqualTo(OsrmTravelDistance.MAX_CONCURRENT_CALLS);
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isGreaterThanOrEqualTo(Duration.ofMillis(1_000));
        assertThat(clientPorts).hasSizeLessThanOrEqualTo(OsrmTravelDistance.MAX_CONCURRENT_CALLS);
        assertThat(calls("ok").count()).isEqualTo(callCount);
    }
}
