package com.medhead.registry.adapters.in.fixtures;

import static org.assertj.core.api.Assertions.assertThat;

import com.medhead.registry.domain.Hospital;
import com.medhead.registry.support.Contracts;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Le jeu {@code contracts/fixtures/scenario.json} reproduit le tableau des exigences §Scénario et n'utilise que
 * des spécialités du référentiel NHS.
 */
class ScenarioFixtureTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    private List<Hospital> scenario() {
        List<FixtureLoader.FixtureHospital> entries = jsonMapper.readValue(
                Contracts.DIR.resolve("fixtures/scenario.json").toFile(), new TypeReference<>() {
                });
        return entries.stream().map(FixtureLoader.FixtureHospital::toHospital).toList();
    }

    @Test
    void reproducesTheThreeHospitalsOfTheScenario() {
        Map<String, Hospital> byName = scenario().stream().collect(Collectors.toMap(Hospital::name, h -> h));

        assertThat(byName).containsOnlyKeys("Hôpital Fred Brooks", "Hôpital Julia Crusher", "Hôpital Beverly Bashir");
        assertThat(byName.get("Hôpital Fred Brooks").availableBeds()).isEqualTo(2);
        assertThat(byName.get("Hôpital Fred Brooks").specialties()).containsExactly("cardiology", "immunology");
        assertThat(byName.get("Hôpital Julia Crusher").availableBeds()).isZero();
        assertThat(byName.get("Hôpital Julia Crusher").specialties()).containsExactly("cardiology");
        assertThat(byName.get("Hôpital Beverly Bashir").availableBeds()).isEqualTo(5);
        assertThat(byName.get("Hôpital Beverly Bashir").specialties())
                .containsExactly("diagnostic-neuropathology", "immunology");
    }

    @Test
    void usesOnlySpecialtiesOfTheNhsReference() {
        JsonNode reference = jsonMapper.readTree(Contracts.DIR.resolve("reference/specialties.json").toFile());
        Set<String> codes = new java.util.HashSet<>();
        reference.forEach(s -> codes.add(s.get("code").asString()));

        assertThat(scenario()).flatExtracting(h -> List.copyOf(h.specialties())).allMatch(codes::contains);
    }

    @Test
    void everyFixtureIsValidAndInsideTheRoutingExtract() throws java.io.IOException {
        JsonNode bbox = jsonMapper.readTree(Contracts.DIR.resolve("fixtures/bbox.json").toFile());
        List<java.nio.file.Path> fixtures;
        try (var files = java.nio.file.Files.list(Contracts.DIR.resolve("fixtures"))) {
            fixtures = files.filter(f -> f.toString().endsWith(".json") && !f.getFileName().toString().equals("bbox.json"))
                    .toList();
        }

        assertThat(fixtures).isNotEmpty();
        for (java.nio.file.Path fixture : fixtures) {
            List<FixtureLoader.FixtureHospital> entries = jsonMapper.readValue(fixture.toFile(), new TypeReference<>() {
            });
            assertThat(entries).as(fixture.getFileName().toString()).isNotEmpty().allSatisfy(e -> {
                e.toHospital();
                assertThat(e.latitude()).isBetween(bbox.get("minLatitude").asDouble(), bbox.get("maxLatitude").asDouble());
                assertThat(e.longitude()).isBetween(bbox.get("minLongitude").asDouble(), bbox.get("maxLongitude").asDouble());
            });
        }
    }
}
