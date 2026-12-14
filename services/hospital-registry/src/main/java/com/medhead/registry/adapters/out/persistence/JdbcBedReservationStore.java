package com.medhead.registry.adapters.out.persistence;

import com.medhead.registry.application.port.BedReservationStore;
import com.medhead.registry.domain.BedStock;
import com.medhead.registry.domain.HospitalId;
import com.medhead.registry.domain.RegistryEvent;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Adaptateur sortant : cycle de réservation en PostgreSQL, sur la source d'écriture (AD-5, AD-13). Le décrément
 * est une mise à jour conditionnée à la version de capacité lue ; la contrainte {@code available_beds >= 0} reste
 * le dernier rempart.
 */
@Component
class JdbcBedReservationStore implements BedReservationStore {

    private final JdbcClient jdbc;
    private final TransactionTemplate transactions;
    private final OutboxWriter outbox;

    JdbcBedReservationStore(JdbcClient jdbc, TransactionTemplate transactions, OutboxWriter outbox) {
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.outbox = outbox;
    }

    @Override
    public <T> T inTransaction(Supplier<T> work) {
        return transactions.execute(status -> work.get());
    }

    @Override
    public boolean markProcessed(UUID eventId) {
        // Un doublon concurrent attend le commit de la première insertion, puis n'insère rien.
        return jdbc.sql("INSERT INTO processed_event (event_id) VALUES (:eventId) ON CONFLICT DO NOTHING")
                .param("eventId", eventId)
                .update() == 1;
    }

    @Override
    public Optional<BedStock> findStock(HospitalId hospitalId) {
        return jdbc.sql("SELECT available_beds, initial_beds, capacity_version FROM hospital WHERE id = :id")
                .param("id", hospitalId.value())
                .query((rs, n) -> new BedStock(hospitalId, rs.getInt("available_beds"), rs.getInt("initial_beds"),
                        rs.getLong("capacity_version")))
                .optional();
    }

    @Override
    public boolean updateStock(BedStock updated, long expectedCapacityVersion) {
        return jdbc.sql("""
                        UPDATE hospital SET available_beds = :beds, capacity_version = :version
                        WHERE id = :id AND capacity_version = :expected""")
                .param("beds", updated.availableBeds())
                .param("version", updated.capacityVersion())
                .param("id", updated.hospitalId().value())
                .param("expected", expectedCapacityVersion)
                .update() == 1;
    }

    @Override
    public void append(List<? extends RegistryEvent> events) {
        outbox.append(events);
    }
}
