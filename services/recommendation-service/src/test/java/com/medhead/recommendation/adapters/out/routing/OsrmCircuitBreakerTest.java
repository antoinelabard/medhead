package com.medhead.recommendation.adapters.out.routing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.medhead.recommendation.application.port.TravelDistanceUnavailableException;
import com.medhead.recommendation.domain.GeoPoint;
import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * Disjoncteur et préchauffage de l'adaptateur OSRM contre un faux serveur dont la santé change en cours de test.
 */
@ExtendWith(OutputCaptureExtension.class)
class OsrmCircuitBreakerTest {

    private static final GeoPoint ORIGIN = new GeoPoint(51.5040, 0.1160);
    private static final List<GeoPoint> DESTINATIONS = List.of(new GeoPoint(51.5160, 0.0700));

    private final AtomicBoolean healthy = new AtomicBoolean(false);
    private final AtomicInteger requests = new AtomicInteger();
    private HttpServer server;
    private OsrmTravelDistance adapter;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            byte[] bytes = (healthy.get() ? "{\"code\":\"Ok\",\"distances\":[[0,1200]]}" : "{\"code\":\"Error\"}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(healthy.get() ? 200 : 500, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        adapter = new OsrmTravelDistance(new RoutingProperties(
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()), Duration.ofMillis(500), 5, 1.3,
                Duration.ofMillis(300)));
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void opensAfterFailuresThenFailsFastWithoutCallingOsrm() {
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(this::call).isInstanceOf(TravelDistanceUnavailableException.class);
        }
        assertThat(adapter.breakerState()).isEqualTo(CircuitBreaker.State.OPEN);
        int before = requests.get();

        assertThatThrownBy(this::call).isInstanceOf(TravelDistanceUnavailableException.class)
                .hasMessageContaining("circuit breaker open");
        assertThat(requests.get()).isEqualTo(before);
    }

    @Test
    void closesAgainAfterTheOpenDurationWhenOsrmIsBack() throws InterruptedException {
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(this::call).isInstanceOf(TravelDistanceUnavailableException.class);
        }
        healthy.set(true);
        Thread.sleep(400);

        assertThat(call()).hasSize(1);
        assertThat(adapter.breakerState()).isEqualTo(CircuitBreaker.State.HALF_OPEN);
        assertThat(call()).hasSize(1);
        assertThat(adapter.breakerState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test
    void warmUpBypassesTheBreakerAndGivesUpAfterItsDuration(CapturedOutput output) {
        OsrmWarmUp warmUp = new OsrmWarmUp(adapter);

        assertThat(warmUp.warmUp(Duration.ofMillis(800))).isFalse();
        assertThat(requests.get()).isGreaterThanOrEqualTo(5);
        assertThat(adapter.breakerState()).isEqualTo(CircuitBreaker.State.CLOSED);
        // Un seul avertissement, sans faux « repli » : aucune recommandation n'est en jeu.
        assertThat(output).contains("OSRM not warmed up").doesNotContain("falling back");

        healthy.set(true);
        assertThat(warmUp.warmUp(Duration.ofSeconds(2))).isTrue();
    }

    private List<?> call() {
        return adapter.distancesMeters(ORIGIN, DESTINATIONS);
    }
}
