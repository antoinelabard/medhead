package com.medhead.registry.adapters.out.persistence;

import com.medhead.registry.application.port.HospitalStore;
import com.medhead.registry.domain.Hospital;
import com.medhead.registry.domain.RegisteredHospital;
import java.util.List;
import java.util.Optional;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Adaptateur sortant : hôpitaux et outbox en PostgreSQL, sur la source d'écriture (AD-6, AD-13).
 * Un import fixe aussi la capacité initiale, celle que remet le réapprovisionnement (AD-18).
 */
@Component
class JdbcHospitalStore implements HospitalStore {

    private final JdbcClient jdbc;
    private final TransactionTemplate transactions;
    private final OutboxWriter outbox;

    JdbcHospitalStore(JdbcClient jdbc, TransactionTemplate transactions, OutboxWriter outbox) {
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.outbox = outbox;
    }

    @Override
    public <T> T inTransaction(Supplier<T> work) {
        return transactions.execute(status -> work.get());
    }

    @Override
    public Optional<RegisteredHospital> findByCodeForUpdate(String code) {
        Optional<Row> row = jdbc.sql("""
                        SELECT id, code, name, latitude, longitude, available_beds, profile_version, capacity_version
                        FROM hospital WHERE code = :code FOR UPDATE""")
                .param("code", code)
                .query((rs, n) -> new Row(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("name"),
                        rs.getDouble("latitude"), rs.getDouble("longitude"), rs.getInt("available_beds"),
                        rs.getLong("profile_version"), rs.getLong("capacity_version")))
                .optional();
        return row.map(r -> {
            List<String> specialties = jdbc.sql("SELECT specialty_code FROM hospital_specialty WHERE hospital_id = :id")
                    .param("id", r.id())
                    .query(String.class)
                    .list();
            Hospital hospital = new Hospital(r.code(), r.name(), r.latitude(), r.longitude(), r.availableBeds(),
                    new TreeSet<>(specialties));
            return new RegisteredHospital(hospital, r.profileVersion(), r.capacityVersion());
        });
    }

    @Override
    public void save(RegisteredHospital.Change change) {
        RegisteredHospital registered = change.hospital();
        Hospital hospital = registered.hospital();
        UUID id = hospital.id().value();
        // Un premier enregistrement (versions 1) est un INSERT simple : si un autre import l'a devancé, la clé
        // primaire fait échouer la transaction au lieu d'écraser ses versions (AD-4 : versions strictement
        // croissantes). Sinon, la ligne est déjà verrouillée par findByCodeForUpdate.
        boolean firstRegistration = registered.profileVersion() == 1 && registered.capacityVersion() == 1;
        jdbc.sql(firstRegistration ? """
                        INSERT INTO hospital (id, code, name, latitude, longitude, available_beds, initial_beds,
                                              profile_version, capacity_version)
                        VALUES (:id, :code, :name, :latitude, :longitude, :beds, :beds, :profileVersion,
                                :capacityVersion)"""
                        : """
                        UPDATE hospital SET name = :name, latitude = :latitude, longitude = :longitude,
                            available_beds = :beds, initial_beds = :beds, profile_version = :profileVersion,
                            capacity_version = :capacityVersion
                        WHERE id = :id AND code = :code""")
                .param("id", id)
                .param("code", hospital.code())
                .param("name", hospital.name())
                .param("latitude", hospital.latitude())
                .param("longitude", hospital.longitude())
                .param("beds", hospital.availableBeds())
                .param("profileVersion", registered.profileVersion())
                .param("capacityVersion", registered.capacityVersion())
                .update();
        jdbc.sql("DELETE FROM hospital_specialty WHERE hospital_id = :id").param("id", id).update();
        for (String specialty : hospital.specialties()) {
            jdbc.sql("INSERT INTO hospital_specialty (hospital_id, specialty_code) VALUES (:id, :code)")
                    .param("id", id)
                    .param("code", specialty)
                    .update();
        }
        outbox.append(change.events());
    }

    private record Row(UUID id, String code, String name, double latitude, double longitude, int availableBeds,
                       long profileVersion, long capacityVersion) {
    }
}
