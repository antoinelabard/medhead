package com.medhead.registry.adapters.out.persistence;

import com.zaxxer.hikari.HikariDataSource;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * Chemins de lecture et d'écriture séparés (AD-13), configurés par {@code MEDHEAD_HOSPITAL_REGISTRY_DB_WRITE_URL}
 * et {@code MEDHEAD_HOSPITAL_REGISTRY_DB_READ_URL}. La source d'écriture est primaire : Flyway, l'import et
 * l'outbox l'utilisent. La source de lecture est réservée aux lectures qui tolèrent un réplica en retard.
 *
 * <p>Le pool de la source d'écriture se règle sous {@code medhead.hospital-registry.db.write.hikari}, notamment
 * {@code maximum-pool-size} ({@code MEDHEAD_HOSPITAL_REGISTRY_DB_WRITE_POOL_SIZE}) : chaque consommateur des demandes
 * de réservation y tient une connexion pendant sa transaction, à côté du relais et des purges de l'outbox.
 */
@Configuration(proxyBeanMethods = false)
class DataSourceConfiguration {

    /** Qualificatif de la source de lecture. */
    static final String READ = "readDataSource";

    @Bean
    @Primary
    @ConfigurationProperties("medhead.hospital-registry.db.write")
    DataSourceProperties writeDataSourceProperties() {
        return new DataSourceProperties();
    }

    @Bean
    @Primary
    @ConfigurationProperties("medhead.hospital-registry.db.write.hikari")
    HikariDataSource writeDataSource(DataSourceProperties writeDataSourceProperties) {
        return writeDataSourceProperties.initializeDataSourceBuilder().type(HikariDataSource.class).build();
    }

    @Bean
    @ConfigurationProperties("medhead.hospital-registry.db.read")
    DataSourceProperties readDataSourceProperties() {
        return new DataSourceProperties();
    }

    @Bean(READ)
    @Qualifier(READ)
    DataSource readDataSource(@Qualifier("readDataSourceProperties") DataSourceProperties readDataSourceProperties) {
        return readDataSourceProperties.initializeDataSourceBuilder().build();
    }
}
