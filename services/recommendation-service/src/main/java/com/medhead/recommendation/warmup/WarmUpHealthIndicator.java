package com.medhead.recommendation.warmup;

import java.util.List;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * Indicateur {@code warmUp}, inclus dans le groupe readiness : l'instance ne reçoit du trafic qu'une fois chaque
 * préchauffage réussi (OSRM sur toute l'emprise, chemin d'envoi Kafka), pour que la première requête ne prenne pas le
 * chemin dégradé (AD-8) ni ne réponde {@code not-requested} faute de connexion établie (AD-5).
 */
@Component("warmUp")
class WarmUpHealthIndicator implements HealthIndicator {

    private final List<WarmUp> warmUps;

    WarmUpHealthIndicator(List<WarmUp> warmUps) {
        this.warmUps = List.copyOf(warmUps);
    }

    @Override
    public Health health() {
        List<String> pending = warmUps.stream().filter(w -> !w.isWarm()).map(WarmUp::name).toList();
        return pending.isEmpty() ? Health.up().build()
                : Health.outOfService().withDetail("reason", "warming up").withDetail("pending", pending).build();
    }
}
