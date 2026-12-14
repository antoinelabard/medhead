package com.medhead.registry.application;

import com.medhead.registry.application.port.BedReservationPort;
import com.medhead.registry.application.port.BedReservationStore;
import com.medhead.registry.domain.BedReservationConfirmed;
import com.medhead.registry.domain.BedReservationDecision;
import com.medhead.registry.domain.BedReservationRejected;
import com.medhead.registry.domain.BedReservationRequest;
import com.medhead.registry.domain.BedStock;
import com.medhead.registry.domain.RegistryEvent;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Cas d'usage : décider d'une demande de réservation de lit (AD-5). Le décrément est conditionné à la version de
 * capacité lue ; en cas de conflit, le stock est relu et la décision reprise. Avec le réapprovisionnement (AD-18),
 * une confirmation publie le décrément puis la remise de la capacité initiale.
 */
public class ProcessBedReservation implements BedReservationPort {

    /** Essais de décrément avant d'abandonner la transaction, que le consommateur retentera. */
    static final int MAX_ATTEMPTS = 5;

    private final BedReservationStore store;
    private final Clock clock;
    private final boolean replenish;

    public ProcessBedReservation(BedReservationStore store, Clock clock, boolean replenish) {
        this.store = Objects.requireNonNull(store, "store");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.replenish = replenish;
    }

    @Override
    public Optional<BedReservationDecision> process(BedReservationRequest request) {
        Objects.requireNonNull(request, "request");
        return store.inTransaction(() -> {
            if (!store.markProcessed(request.eventId())) {
                return Optional.empty();
            }
            for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
                Optional<BedStock> stock = store.findStock(request.hospitalId());
                if (stock.isEmpty()) {
                    return Optional.of(reject(request, BedReservationRejected.Reason.UNKNOWN_HOSPITAL));
                }
                Optional<BedStock> reserved = stock.get().reserve();
                if (reserved.isEmpty()) {
                    return Optional.of(reject(request, BedReservationRejected.Reason.NO_BED_AVAILABLE));
                }
                BedReservationConfirmed confirmed = new BedReservationConfirmed(request.recommendationId(),
                        request.hospitalId(), clock.instant());
                List<RegistryEvent> events = new ArrayList<>(List.of(confirmed, reserved.get().capacityChanged()));
                BedStock stored = reserved.get();
                if (replenish) {
                    stored = stored.replenished();
                    events.add(stored.capacityChanged());
                }
                if (store.updateStock(stored, stock.get().capacityVersion())) {
                    store.append(events);
                    return Optional.of(confirmed);
                }
            }
            throw new ConcurrentCapacityChangeException(MAX_ATTEMPTS);
        });
    }

    private BedReservationDecision reject(BedReservationRequest request, BedReservationRejected.Reason reason) {
        BedReservationRejected rejected = new BedReservationRejected(request.recommendationId(),
                request.hospitalId(), reason, clock.instant());
        store.append(List.of(rejected));
        return rejected;
    }

    /** La capacité a changé à chaque essai : la transaction est annulée, la demande sera retraitée. */
    public static final class ConcurrentCapacityChangeException extends RuntimeException {

        ConcurrentCapacityChangeException(int attempts) {
            super("Capacity changed concurrently on " + attempts + " attempts");
        }
    }
}
