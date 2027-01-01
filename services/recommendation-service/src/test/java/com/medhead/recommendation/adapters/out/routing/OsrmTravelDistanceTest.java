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
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * Adaptateur OSRM contre un faux serveur HTTP : requête émise, réponses valides, injoignables, en erreur ou lentes,
 * et histogramme des appels par issue.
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
    void aBodyCutByTheReadTimeoutIsTimedAsTimeout() throws IOException {
        // En-têtes tout de suite, corps après le délai : le client coupe le flux sans HttpTimeoutException.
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

        assertThatThrownBy(() -> adapter.distancesMeters(ORIGIN, DESTINATIONS))
                .isInstanceOf(TravelDistanceUnavailableException.class);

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
}
