package com.medhead.recommendation.adapters.in.kafka;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * Indicateur {@code localView}, inclus dans le groupe readiness : l'instance ne reçoit du trafic qu'une fois sa
 * copie locale rattrapée (AD-7).
 */
@Component("localView")
class LocalViewHealthIndicator implements HealthIndicator {

    private final HospitalStateConsumer consumer;

    LocalViewHealthIndicator(HospitalStateConsumer consumer) {
        this.consumer = consumer;
    }

    @Override
    public Health health() {
        return consumer.isCaughtUp() ? Health.up().build()
                : Health.outOfService().withDetail("reason", "local view catching up").build();
    }
}
