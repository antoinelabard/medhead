package com.medhead.recommendation.adapters.out.routing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.medhead.recommendation.domain.GeoPoint;
import com.medhead.recommendation.support.IntegrationTest;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.OptionalDouble;
import org.junit.jupiter.api.Test;

/**
 * Adaptateur contre l'image de données OSRM réelle : de part et d'autre de la Tamise, le plus proche à vol d'oiseau
 * n'est pas le plus proche par la route ({@code contracts/fixtures/road-vs-crow.json}).
 */
class OsrmContainerTest extends IntegrationTest {

    @Test
    void roadDistancesAcrossTheThamesFromThamesmead() {
        OsrmTravelDistance adapter = new OsrmTravelDistance(new RoutingProperties(URI.create(osrmUrl()),
                Duration.ofSeconds(5), 5, 1.3, Duration.ofSeconds(5)));
        GeoPoint thamesmead = new GeoPoint(51.5040, 0.1160);
        GeoPoint beckton = new GeoPoint(51.5160, 0.0700);
        GeoPoint plumstead = new GeoPoint(51.4890, 0.0590);

        List<OptionalDouble> distances = adapter.distancesMeters(thamesmead, List.of(beckton, plumstead));

        assertThat(thamesmead.distanceMetersTo(beckton)).isLessThan(thamesmead.distanceMetersTo(plumstead));
        assertThat(distances.get(0).getAsDouble()).isCloseTo(9_997, within(300.0));
        assertThat(distances.get(1).getAsDouble()).isCloseTo(6_756, within(300.0));
    }
}
