package com.medhead.recommendation.adapters.out.routing;

import com.medhead.recommendation.application.port.TravelDistanceUnavailableException;
import com.medhead.recommendation.domain.GeoPoint;
import com.medhead.recommendation.domain.ServiceArea;
import com.medhead.recommendation.warmup.WarmUp;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Préchauffe OSRM sur toute l'emprise couverte ({@code contracts/fixtures/bbox.json}) avant que l'instance se déclare
 * prête (AD-8, F17) : l'emprise est découpée en une grille de {@value #GRID} × {@value #GRID} zones ; une tentative
 * appelle {@code table} depuis le centre de chaque zone vers les centres des zones voisines, hors disjoncteur et au
 * délai réel. Elle ne réussit que si chaque zone a répondu dans le délai ; sinon, nouvelle tentative en tâche de fond
 * ({@link WarmUp}). Ni l'URL ni les coordonnées ne sont journalisées (AD-15).
 */
@Component
class OsrmWarmUp extends WarmUp {

    /** Zones par côté de la grille (densité ajustable selon la mesure). */
    static final int GRID = 6;

    private final OsrmTravelDistance osrm;
    private final List<Zone> zones;

    @Autowired
    OsrmWarmUp(OsrmTravelDistance osrm, ServiceArea area) {
        this(osrm, area, RETRY_DELAY);
    }

    OsrmWarmUp(OsrmTravelDistance osrm, ServiceArea area, Duration retryDelay) {
        super("OSRM", retryDelay);
        this.osrm = osrm;
        this.zones = zones(area);
    }

    /** Une tentative : chaque zone de la grille, dans l'ordre ; échec si l'une n'a pas répondu dans le délai. */
    @Override
    protected void attempt() throws InterruptedException {
        int failed = 0;
        String lastFailure = null;
        for (Zone zone : zones) {
            if (stopping()) {
                throw new InterruptedException("warm-up stopped");
            }
            try {
                osrm.warmUp(zone.center(), zone.neighbours());
            } catch (TravelDistanceUnavailableException e) {
                failed++;
                lastFailure = e.getMessage();
            }
        }
        if (failed > 0) {
            throw new Failure(failed + "/" + zones.size() + " zones without a response in time, last: " + lastFailure);
        }
    }

    /** Zones de la grille, pour les tests. */
    List<Zone> zones() {
        return zones;
    }

    /** Centres des zones de la grille sur l'emprise, chacun avec les centres de ses voisines (3 à 8). */
    static List<Zone> zones(ServiceArea area) {
        double latStep = (area.maxLatitude() - area.minLatitude()) / GRID;
        double lonStep = (area.maxLongitude() - area.minLongitude()) / GRID;
        GeoPoint[][] centers = new GeoPoint[GRID][GRID];
        for (int row = 0; row < GRID; row++) {
            for (int col = 0; col < GRID; col++) {
                centers[row][col] = new GeoPoint(area.minLatitude() + (row + 0.5) * latStep,
                        area.minLongitude() + (col + 0.5) * lonStep);
            }
        }
        List<Zone> zones = new ArrayList<>(GRID * GRID);
        for (int row = 0; row < GRID; row++) {
            for (int col = 0; col < GRID; col++) {
                List<GeoPoint> neighbours = new ArrayList<>(8);
                for (int r = Math.max(0, row - 1); r <= Math.min(GRID - 1, row + 1); r++) {
                    for (int c = Math.max(0, col - 1); c <= Math.min(GRID - 1, col + 1); c++) {
                        if (r != row || c != col) {
                            neighbours.add(centers[r][c]);
                        }
                    }
                }
                zones.add(new Zone(centers[row][col], List.copyOf(neighbours)));
            }
        }
        return List.copyOf(zones);
    }

    /** Zone de la grille : son centre et les centres de ses voisines. */
    record Zone(GeoPoint center, List<GeoPoint> neighbours) {
    }
}
