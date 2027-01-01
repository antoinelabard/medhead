package com.medhead.recommendation.adapters.out.routing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.medhead.recommendation.domain.GeoPoint;
import com.medhead.recommendation.support.IntegrationTest;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.OptionalDouble;
import org.junit.jupiter.api.Test;

/**
 * Adaptateur contre l'image de données OSRM réelle : de part et d'autre de la Tamise, le plus proche à vol d'oiseau
 * n'est pas le plus proche par la route ({@code contracts/fixtures/road-vs-crow.json}) ; les coordonnées des requêtes
 * n'apparaissent pas dans les journaux d'OSRM (R7, AD-15).
 */
class OsrmContainerTest extends IntegrationTest {

    @Test
    void roadDistancesAcrossTheThamesFromThamesmead() {
        OsrmTravelDistance adapter = new OsrmTravelDistance(new RoutingProperties(URI.create(osrmUrl()),
                Duration.ofSeconds(5), 5, 1.3, Duration.ofSeconds(5)), new SimpleMeterRegistry());
        GeoPoint thamesmead = new GeoPoint(51.5040, 0.1160);
        GeoPoint beckton = new GeoPoint(51.5160, 0.0700);
        GeoPoint plumstead = new GeoPoint(51.4890, 0.0590);

        List<OptionalDouble> distances = adapter.distancesMeters(thamesmead, List.of(beckton, plumstead));

        assertThat(thamesmead.distanceMetersTo(beckton)).isLessThan(thamesmead.distanceMetersTo(plumstead));
        assertThat(distances.get(0).getAsDouble()).isCloseTo(9_997, within(300.0));
        assertThat(distances.get(1).getAsDouble()).isCloseTo(6_756, within(300.0));
    }

    @Test
    void osrmDoesNotLogRequestCoordinates() {
        OsrmTravelDistance adapter = new OsrmTravelDistance(new RoutingProperties(URI.create(osrmUrl()),
                Duration.ofSeconds(5), 5, 1.3, Duration.ofSeconds(5)), new SimpleMeterRegistry());
        GeoPoint emergency = new GeoPoint(51.4975, 0.1234);

        List<OptionalDouble> distances = adapter.distancesMeters(emergency, List.of(new GeoPoint(51.4890, 0.0590)));

        // Réponse par la route (une recommandation serait degraded: false) : OSRM a bien traité la requête.
        assertThat(distances.get(0)).isPresent();
        // Au niveau INFO, osrm-routed écrit « … /table/v1/driving/0.123400,51.497500;… » pour chaque requête.
        // Ni l'urgence ni l'hôpital candidat.
        assertThat(OSRM.getLogs()).doesNotContain("/table/v1/")
                .doesNotContain("0.1234").doesNotContain("51.4975")
                .doesNotContain("0.059").doesNotContain("51.489");
    }
}
