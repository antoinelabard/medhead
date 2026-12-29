package com.medhead.recommendation.warmup;

import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;

/**
 * Préchauffage d'une dépendance avant que l'instance se déclare prête (AD-7, AD-8) : lancé au démarrage dans un fil
 * à part, il répète une tentative bornée toutes les {@link #RETRY_DELAY} jusqu'à la réussite, avec un avertissement
 * par échec, puis s'arrête pour de bon : aucun nouveau préchauffage une fois l'instance chaude. L'indicateur
 * {@code warmUp} du groupe readiness reste hors service tant qu'un préchauffage n'a pas réussi. Spring Boot passe
 * {@code readinessState} à « prêt » après les {@code ApplicationRunner}, même en échec : d'où cet indicateur.
 *
 * <p>Arrêt propre : à la fermeture du contexte, le fil est interrompu et la tentative en cours abandonnée.
 * Les avertissements ne citent que le message de {@link Failure}, écrit sans coordonnées (AD-15), ou le seul type
 * d'une autre exception.
 */
public abstract class WarmUp implements ApplicationRunner, DisposableBean {

    /** Délai entre deux tentatives (entre 1 et 2 s). */
    public static final Duration RETRY_DELAY = Duration.ofMillis(1_500);

    private final Logger log = LoggerFactory.getLogger(getClass());
    private final String name;
    private final Duration retryDelay;
    private volatile boolean warm;
    private volatile boolean stopped;
    private Thread worker;

    protected WarmUp(String name, Duration retryDelay) {
        if (retryDelay == null || retryDelay.isNegative() || retryDelay.isZero()) {
            throw new IllegalArgumentException("retryDelay must be positive");
        }
        this.name = name;
        this.retryDelay = retryDelay;
    }

    /** Nom de la dépendance préchauffée, repris par l'indicateur et les journaux. */
    public final String name() {
        return name;
    }

    /** Vrai une fois une tentative réussie ; ne redevient jamais faux. */
    public final boolean isWarm() {
        return warm;
    }

    /**
     * Une tentative, bornée dans le temps.
     *
     * @throws Failure              échec attendu, avec un message sans coordonnées
     * @throws InterruptedException fil interrompu : le préchauffage s'arrête
     */
    protected abstract void attempt() throws InterruptedException;

    /** Vrai quand le préchauffage doit s'arrêter : une tentative longue le vérifie entre deux étapes. */
    protected final boolean stopping() {
        return stopped || Thread.currentThread().isInterrupted();
    }

    @Override
    public final void run(ApplicationArguments args) {
        start();
    }

    /** Lance le préchauffage en tâche de fond ; sans effet s'il est déjà lancé. */
    public final synchronized void start() {
        if (worker == null && !stopped) {
            worker = Thread.ofPlatform().daemon().name("warm-up-" + name).start(this::loop);
        }
    }

    private void loop() {
        while (!stopping()) {
            try {
                attempt();
                if (stopping()) {
                    return;
                }
                warm = true;
                log.info("{} warmed up", name);
                return;
            } catch (InterruptedException e) {
                return;
            } catch (Failure e) {
                if (stopping()) {
                    return;
                }
                log.warn("{} not warmed up, retrying in {} ms ({})", name, retryDelay.toMillis(), e.getMessage());
            } catch (VirtualMachineError e) {
                log.warn("{} not warmed up, stopping ({})", name, e.getClass().getSimpleName());
                throw e;
            } catch (RuntimeException | Error e) {
                // Autre Error (ex. ExceptionInInitializerError) : sans cette prise, le fil mourrait sans trace et
                // la readiness resterait hors service pour toujours.
                if (stopping()) {
                    return;
                }
                log.warn("{} not warmed up, retrying in {} ms ({})", name, retryDelay.toMillis(),
                        e.getClass().getSimpleName());
            }
            try {
                Thread.sleep(retryDelay);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    /** Arrête le préchauffage : interrompt le fil et attend sa fin, 5 s au plus. */
    @Override
    public void destroy() throws InterruptedException {
        Thread current;
        synchronized (this) {
            stopped = true;
            current = worker;
        }
        if (current != null) {
            current.interrupt();
            current.join(Duration.ofSeconds(5));
        }
    }

    /** Fil de préchauffage terminé (réussi ou arrêté), pour les tests. */
    public final synchronized boolean finished() {
        return worker != null && !worker.isAlive();
    }

    /** Échec attendu d'une tentative ; le message ne contient ni URL ni coordonnées (AD-15). */
    public static class Failure extends RuntimeException {

        public Failure(String message) {
            super(message, null, false, false);
        }
    }
}
