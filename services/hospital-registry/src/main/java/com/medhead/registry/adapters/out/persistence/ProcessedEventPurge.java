package com.medhead.registry.adapters.out.persistence;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Purge horaire de {@code processed_event} : une demande plus ancienne que la rétention du topic
 * {@code bed-reservation-requested} (7 jours, AD-3) ne peut plus être relue, son identifiant ne sert plus à détecter
 * un doublon. Un jour de marge couvre une demande relue juste avant son expiration.
 */
@Component
class ProcessedEventPurge {

    private static final Logger log = LoggerFactory.getLogger(ProcessedEventPurge.class);

    private final JdbcClient jdbc;

    ProcessedEventPurge(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT1M")
    void purge() {
        try {
            int purged = jdbc.sql("DELETE FROM processed_event WHERE processed_at < now() - interval '8 days'").update();
            if (purged > 0) {
                log.info("Purged {} processed bed reservation requests older than 8 days", purged);
            }
        } catch (RuntimeException e) {
            log.warn("Processed event purge failed, retrying next hour: {}", e.getMessage());
        }
    }
}
