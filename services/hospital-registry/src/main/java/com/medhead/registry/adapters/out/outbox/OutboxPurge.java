package com.medhead.registry.adapters.out.outbox;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Purge de l'outbox (F12) : supprime les lignes relayées depuis plus longtemps que la rétention, par lots suivant
 * l'ordre de publication, chaque lot dans sa propre transaction courte, jusqu'à un lot incomplet. Une ligne non publiée
 * n'est jamais lue ni touchée, quel que soit son âge, et la purge ne prend pas le verrou du relais (AD-6) : elle ne
 * supprime que des lignes que le relais ne relit plus. En cas d'échec, elle avertit et réessaie au passage suivant.
 *
 * Le planificateur de Spring, partagé avec le relais, ne fait que confier le passage au fil propre de la purge : un
 * passage long ne retarde jamais le relais. Un cycle qui trouve le passage précédent encore en cours est sauté.
 */
@Component
class OutboxPurge implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(OutboxPurge.class);

    /**
     * Sélection d'un lot : lignes relayées et expirées, les plus anciennement relayées d'abord (le relais marque dans
     * l'ordre de séquence), lues par l'index partiel {@code outbox_published} (migration {@code V3}) : les lignes
     * non relayées et les lignes récentes ne sont jamais parcourues. Sur l'outbox d'un tir, PostgreSQL lit l'index
     * dans l'ordre (Index Only Scan, sans tri) ; quand le lot dépasse les lignes expirées, il peut aussi trier ces
     * seules lignes.
     */
    static final String SELECT_BATCH = """
            SELECT sequence FROM outbox
            WHERE published_at IS NOT NULL
              AND published_at < now() - make_interval(secs => :retentionSeconds)
            ORDER BY published_at, sequence LIMIT :batch""";

    private final JdbcClient jdbc;
    private final OutboxPurgeProperties properties;
    private final ExecutorService executor =
            Executors.newSingleThreadExecutor(Thread.ofVirtual().name("outbox-purge").factory());
    private final AtomicBoolean running = new AtomicBoolean();

    OutboxPurge(JdbcClient jdbc, OutboxPurgeProperties properties) {
        this.jdbc = jdbc;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${medhead.hospital-registry.outbox.purge.interval:1m}",
            initialDelayString = "${medhead.hospital-registry.outbox.purge.initial-delay:1m}")
    void purge() {
        if (!running.compareAndSet(false, true)) {
            log.debug("Previous outbox purge still running, skipping this cycle");
            return;
        }
        try {
            executor.execute(() -> {
                try {
                    purgePass();
                } finally {
                    running.set(false);
                }
            });
        } catch (RejectedExecutionException e) {
            running.set(false);
        }
    }

    /** Un passage complet, sur le fil appelant : lots successifs jusqu'à un lot incomplet. */
    void purgePass() {
        long purged = 0;
        try {
            int deleted;
            do {
                deleted = purgeBatch();
                purged += deleted;
            } while (deleted == properties.batchSize());
        } catch (RuntimeException e) {
            log.warn("Outbox purge failed after {} rows, retrying on next cycle: {}", purged, e.getMessage());
            return;
        }
        if (purged > 0) {
            log.info("Purged {} outbox rows published more than {} ago", purged, properties.retention());
        }
    }

    @Override
    public void destroy() throws InterruptedException {
        executor.shutdown();
        if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
            executor.shutdownNow();
        }
    }

    /**
     * Supprime au plus un lot de lignes relayées et expirées, les plus anciennement relayées d'abord. Hors de toute
     * transaction englobante, l'instruction est validée seule.
     *
     * @return nombre de lignes supprimées
     */
    int purgeBatch() {
        return jdbc.sql("DELETE FROM outbox WHERE sequence IN (" + SELECT_BATCH + ")")
                .param("retentionSeconds", properties.retention().toMillis() / 1000.0)
                .param("batch", properties.batchSize())
                .update();
    }
}
