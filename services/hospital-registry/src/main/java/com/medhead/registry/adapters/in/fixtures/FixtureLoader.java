package com.medhead.registry.adapters.in.fixtures;

import com.medhead.registry.application.port.HospitalImportPort;
import com.medhead.registry.domain.Hospital;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.json.JsonMapper;

/**
 * Adaptateur entrant : charge au démarrage les jeux factices listés par {@code MEDHEAD_HOSPITAL_REGISTRY_FIXTURES}
 * et les fait entrer par {@link HospitalImportPort} (AD-18). Tous les jeux sont lus et validés avant la première
 * écriture : un jeu invalide empêche le démarrage sans rien écrire.
 */
@Component
class FixtureLoader implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(FixtureLoader.class);
    private static final TypeReference<List<FixtureHospital>> ENTRIES = new TypeReference<>() {
    };

    private final HospitalImportPort hospitalImport;
    private final FixturesProperties properties;
    private final ObjectReader reader;

    FixtureLoader(HospitalImportPort hospitalImport, FixturesProperties properties, JsonMapper jsonMapper) {
        this.hospitalImport = hospitalImport;
        this.properties = properties;
        // Strict : un champ mal orthographié ou absent (par exemple des lits) est une erreur, jamais un 0 implicite.
        this.reader = jsonMapper.readerFor(ENTRIES).with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES,
                DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES,
                DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES,
                DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES);
    }

    @Override
    public void run(ApplicationArguments args) {
        if (properties.fixtures().isEmpty()) {
            log.info("No hospital fixtures configured");
            return;
        }
        List<Hospital> hospitals = new ArrayList<>();
        for (Resource resource : properties.fixtures()) {
            hospitals.addAll(read(resource));
        }
        int changed = hospitalImport.importHospitals(hospitals);
        log.info("Hospital fixtures imported: {} hospitals, {} created or changed", hospitals.size(), changed);
    }

    private List<Hospital> read(Resource resource) {
        List<FixtureHospital> entries;
        try (InputStream in = resource.getInputStream()) {
            entries = reader.readValue(in);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read hospital fixtures " + resource.getDescription(), e);
        } catch (JacksonException e) {
            throw new IllegalArgumentException("Invalid hospital fixtures " + resource.getDescription()
                    + ": " + e.getOriginalMessage(), e);
        }
        return entries.stream().map(FixtureHospital::toHospital).toList();
    }

    /** Entrée d'un jeu de {@code contracts/fixtures/}, sans {@code hospitalId} : il est dérivé du code. */
    record FixtureHospital(String code, String name, double latitude, double longitude, int availableBeds,
                           Set<String> specialties) {

        Hospital toHospital() {
            return Hospital.of(code, name, latitude, longitude, availableBeds, specialties);
        }
    }
}
