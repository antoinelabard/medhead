package com.medhead.registry.adapters.in.fixtures;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.core.io.Resource;

/**
 * Jeux factices chargés au démarrage ({@code MEDHEAD_HOSPITAL_REGISTRY_FIXTURES}, liste séparée par des virgules,
 * par exemple {@code classpath:fixtures/scenario.json}) ; vide, rien n'est chargé.
 *
 * @param fixtures ressources JSON au format de {@code contracts/fixtures/}
 */
@ConfigurationProperties("medhead.hospital-registry")
record FixturesProperties(@DefaultValue List<Resource> fixtures) {
}
