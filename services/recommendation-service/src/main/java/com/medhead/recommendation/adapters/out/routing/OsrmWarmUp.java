package com.medhead.recommendation.adapters.out.routing;

import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Préchauffe OSRM avant que le service se déclare prêt (la readiness passe à « prêt » après les
 * {@code ApplicationRunner}) : appels répétés jusqu'à deux réponses dans le délai, 5 s au plus. En cas d'échec, le
 * service démarre quand même ; les premières recommandations retomberont sur le vol d'oiseau.
 */
@Component
class OsrmWarmUp implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(OsrmWarmUp.class);
    static final Duration MAX_DURATION = Duration.ofSeconds(5);
    private static final int REQUIRED_SUCCESSES = 2;

    private final OsrmTravelDistance osrm;

    OsrmWarmUp(OsrmTravelDistance osrm) {
        this.osrm = osrm;
    }

    @Override
    public void run(ApplicationArguments args) {
        warmUp(MAX_DURATION);
    }

    /** @return vrai si OSRM a répondu deux fois dans le délai avant la fin de la durée donnée */
    boolean warmUp(Duration maxDuration) {
        long deadline = System.nanoTime() + maxDuration.toNanos();
        int successes = 0;
        while (System.nanoTime() < deadline) {
            if (osrm.warmUp()) {
                if (++successes >= REQUIRED_SUCCESSES) {
                    return true;
                }
            } else if (!pause()) {
                break;
            }
        }
        log.warn("OSRM not warmed up at startup, first recommendations may fall back to crow-flight distance");
        return false;
    }

    /** @return faux si le fil est interrompu : le préchauffage s'arrête alors. */
    private static boolean pause() {
        try {
            Thread.sleep(100);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
