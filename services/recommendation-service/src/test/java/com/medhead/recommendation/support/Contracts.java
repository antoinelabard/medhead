package com.medhead.recommendation.support;

import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.nio.file.Files;
import java.nio.file.Path;
import tools.jackson.databind.json.JsonMapper;

/**
 * Accès aux contrats partagés de {@code contracts/} depuis les tests.
 */
public final class Contracts {

    public static final Path DIR = Path.of(System.getProperty("medhead.contracts.dir", "../../contracts"));

    private Contracts() {
    }

    /** JSON Schema d'un événement de {@code contracts/events/}, par exemple {@code hospital-profile-changed.v1}. */
    public static Schema eventSchema(String name) {
        try {
            String schema = Files.readString(DIR.resolve("events").resolve(name + ".schema.json"));
            return SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
                    .getSchema(JsonMapper.builder().build().readTree(schema));
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
