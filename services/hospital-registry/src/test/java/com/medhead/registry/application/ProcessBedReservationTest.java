package com.medhead.registry.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.medhead.registry.application.port.BedReservationStore;
import com.medhead.registry.domain.BedReservationConfirmed;
import com.medhead.registry.domain.BedReservationRejected;
import com.medhead.registry.domain.BedReservationRequest;
import com.medhead.registry.domain.BedStock;
import com.medhead.registry.domain.HospitalCapacityChanged;
import com.medhead.registry.domain.HospitalId;
import com.medhead.registry.domain.RegistryEvent;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

class ProcessBedReservationTest {

    private static final Instant NOW = Instant.parse("2026-12-14T10:00:00Z");
    private static final HospitalId FRED_BROOKS = HospitalId.fromCode("fred-brooks");
    private static final UUID RECOMMENDATION = UUID.fromString("8f0d1c52-3a3b-4f4e-9d5e-2b8c7a6f1e01");

    private final InMemoryStore store = new InMemoryStore();
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    @Test
    void aBedIsReservedAndTheNewCapacityPublished() {
        store.stocks.put(FRED_BROOKS, new BedStock(FRED_BROOKS, 2, 2, 3));

        var decision = new ProcessBedReservation(store, clock, false).process(request(UUID.randomUUID()));

        BedReservationConfirmed confirmed = new BedReservationConfirmed(RECOMMENDATION, FRED_BROOKS, NOW);
        assertThat(decision).contains(confirmed);
        assertThat(store.stocks.get(FRED_BROOKS)).isEqualTo(new BedStock(FRED_BROOKS, 1, 2, 4));
        assertThat(store.outbox).containsExactly(confirmed, new HospitalCapacityChanged(FRED_BROOKS, 4, 1));
    }

    @Test
    void noBedLeftIsRejectedWithoutCapacityEvent() {
        store.stocks.put(FRED_BROOKS, new BedStock(FRED_BROOKS, 0, 0, 3));

        var decision = new ProcessBedReservation(store, clock, false).process(request(UUID.randomUUID()));

        BedReservationRejected rejected = new BedReservationRejected(RECOMMENDATION, FRED_BROOKS,
                BedReservationRejected.Reason.NO_BED_AVAILABLE, NOW);
        assertThat(decision).contains(rejected);
        assertThat(store.outbox).containsExactly(rejected);
        assertThat(store.stocks.get(FRED_BROOKS).capacityVersion()).isEqualTo(3);
    }

    @Test
    void unknownHospitalIsRejected() {
        var decision = new ProcessBedReservation(store, clock, false).process(request(UUID.randomUUID()));

        assertThat(decision).containsInstanceOf(BedReservationRejected.class);
        assertThat(((BedReservationRejected) decision.orElseThrow()).reason())
                .isEqualTo(BedReservationRejected.Reason.UNKNOWN_HOSPITAL);
    }

    @Test
    void aDuplicateRequestProducesNothing() {
        store.stocks.put(FRED_BROOKS, new BedStock(FRED_BROOKS, 2, 2, 3));
        ProcessBedReservation process = new ProcessBedReservation(store, clock, false);
        UUID eventId = UUID.randomUUID();

        process.process(request(eventId));
        var second = process.process(request(eventId));

        assertThat(second).isEmpty();
        assertThat(store.stocks.get(FRED_BROOKS).availableBeds()).isEqualTo(1);
        assertThat(store.outbox).hasSize(2);
    }

    @Test
    void aConcurrentCapacityChangeIsReadAgainBeforeDeciding() {
        store.stocks.put(FRED_BROOKS, new BedStock(FRED_BROOKS, 1, 2, 3));
        // Une autre réservation prend le dernier lit entre la lecture et l'écriture.
        store.beforeNextUpdate = () -> store.stocks.put(FRED_BROOKS, new BedStock(FRED_BROOKS, 0, 2, 4));

        var decision = new ProcessBedReservation(store, clock, false).process(request(UUID.randomUUID()));

        assertThat(decision).containsInstanceOf(BedReservationRejected.class);
        assertThat(store.stocks.get(FRED_BROOKS)).isEqualTo(new BedStock(FRED_BROOKS, 0, 2, 4));
    }

    @Test
    void repeatedConflictsAbortTheTransactionForALaterRetry() {
        store.stocks.put(FRED_BROOKS, new BedStock(FRED_BROOKS, 2, 2, 3));
        store.alwaysConflict = true;

        assertThatThrownBy(() -> new ProcessBedReservation(store, clock, false).process(request(UUID.randomUUID())))
                .isInstanceOf(ProcessBedReservation.ConcurrentCapacityChangeException.class);
        assertThat(store.outbox).isEmpty();
        assertThat(store.processed).isEmpty();
    }

    @Test
    void replenishingPublishesTheDecrementThenTheInitialCapacity() {
        store.stocks.put(FRED_BROOKS, new BedStock(FRED_BROOKS, 2, 2, 3));

        new ProcessBedReservation(store, clock, true).process(request(UUID.randomUUID()));

        assertThat(store.stocks.get(FRED_BROOKS)).isEqualTo(new BedStock(FRED_BROOKS, 2, 2, 5));
        assertThat(store.outbox).containsExactly(new BedReservationConfirmed(RECOMMENDATION, FRED_BROOKS, NOW),
                new HospitalCapacityChanged(FRED_BROOKS, 4, 1), new HospitalCapacityChanged(FRED_BROOKS, 5, 2));
    }

    private static BedReservationRequest request(UUID eventId) {
        return new BedReservationRequest(eventId, RECOMMENDATION, FRED_BROOKS);
    }

    /** Store en mémoire : une transaction annulée n'enregistre ni demande traitée ni événement. */
    private static final class InMemoryStore implements BedReservationStore {

        final Map<HospitalId, BedStock> stocks = new HashMap<>();
        final Set<UUID> processed = new HashSet<>();
        final List<RegistryEvent> outbox = new ArrayList<>();
        Runnable beforeNextUpdate;
        boolean alwaysConflict;

        @Override
        public <T> T inTransaction(Supplier<T> work) {
            Set<UUID> processedBefore = new HashSet<>(processed);
            int outboxBefore = outbox.size();
            try {
                return work.get();
            } catch (RuntimeException e) {
                processed.retainAll(processedBefore);
                outbox.subList(outboxBefore, outbox.size()).clear();
                throw e;
            }
        }

        @Override
        public boolean markProcessed(UUID eventId) {
            return processed.add(eventId);
        }

        @Override
        public Optional<BedStock> findStock(HospitalId hospitalId) {
            return Optional.ofNullable(stocks.get(hospitalId));
        }

        @Override
        public boolean updateStock(BedStock updated, long expectedCapacityVersion) {
            if (beforeNextUpdate != null) {
                beforeNextUpdate.run();
                beforeNextUpdate = null;
            }
            BedStock current = stocks.get(updated.hospitalId());
            if (alwaysConflict || current.capacityVersion() != expectedCapacityVersion) {
                return false;
            }
            stocks.put(updated.hospitalId(), updated);
            return true;
        }

        @Override
        public void append(List<? extends RegistryEvent> events) {
            outbox.addAll(events);
        }
    }
}
