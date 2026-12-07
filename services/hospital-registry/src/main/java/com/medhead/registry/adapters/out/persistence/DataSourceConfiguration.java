package com.medhead.registry.adapters.out.persistence;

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
    DataSource writeDataSource(DataSourceProperties writeDataSourceProperties) {
        return writeDataSourceProperties.initializeDataSourceBuilder().build();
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
