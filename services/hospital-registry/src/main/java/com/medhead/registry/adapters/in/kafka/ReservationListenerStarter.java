package com.medhead.registry.adapters.in.kafka;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.stereotype.Component;

/**
 * Démarre le consommateur de réservations une fois l'application prête, donc après l'import des jeux factices
 * (AD-18) : une demande en attente dans Kafka n'est jamais décidée sur un registre encore vide ou sur une capacité
 * que l'import va remplacer. {@code spring.kafka.listener.auto-startup=false} le laisse arrêté.
 */
@Component
class ReservationListenerStarter {

    private final KafkaListenerEndpointRegistry registry;
    private final boolean autoStartup;

    ReservationListenerStarter(KafkaListenerEndpointRegistry registry,
                               @Value("${spring.kafka.listener.auto-startup:true}") boolean autoStartup) {
        this.registry = registry;
        this.autoStartup = autoStartup;
    }

    @EventListener(ApplicationReadyEvent.class)
    void startAfterImport() {
        if (autoStartup) {
            registry.getListenerContainer(BedReservationListener.LISTENER_ID).start();
        }
    }
}
