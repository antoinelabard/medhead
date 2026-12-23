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
 * Le jeu {@code contracts/fixtures/scenario.json} reproduit le tableau des exigences §Scénario ; tous les jeux
 * n'utilisent que des spécialités du référentiel NHS, et {@code load-2000.json} offre chacune d'elles dans au moins
 * 20 hôpitaux.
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

    private Set<String> referenceCodes() {
        JsonNode reference = jsonMapper.readTree(Contracts.DIR.resolve("reference/specialties.json").toFile());
        Set<String> codes = new java.util.HashSet<>();
        reference.forEach(s -> codes.add(s.get("code").asString()));
        return codes;
    }

    private List<java.nio.file.Path> fixtureFiles() throws java.io.IOException {
        try (var files = java.nio.file.Files.list(Contracts.DIR.resolve("fixtures"))) {
            return files.filter(f -> f.toString().endsWith(".json") && !f.getFileName().toString().equals("bbox.json"))
                    .toList();
        }
    }

    private List<FixtureLoader.FixtureHospital> entries(java.nio.file.Path fixture) {
        return jsonMapper.readValue(fixture.toFile(), new TypeReference<>() {
        });
    }

    @Test
    void everyFixtureUsesOnlySpecialtiesOfTheNhsReference() throws java.io.IOException {
        Set<String> codes = referenceCodes();

        assertThat(fixtureFiles()).isNotEmpty().allSatisfy(fixture -> assertThat(entries(fixture))
                .as(fixture.getFileName().toString())
                .flatExtracting(e -> List.copyOf(e.specialties())).allMatch(codes::contains));
    }

    @Test
    void everyReferenceSpecialtyIsOfferedByAtLeastTwentyLoadHospitals() {
        Map<String, Long> offeredBy = entries(Contracts.DIR.resolve("fixtures/load-2000.json")).stream()
                .flatMap(e -> e.specialties().stream())
                .collect(Collectors.groupingBy(code -> code, Collectors.counting()));

        assertThat(referenceCodes()).isNotEmpty()
                .allSatisfy(code -> assertThat(offeredBy.getOrDefault(code, 0L)).as(code).isGreaterThanOrEqualTo(20));
    }

    @Test
    void everyFixtureIsValidAndInsideTheRoutingExtract() throws java.io.IOException {
        JsonNode bbox = jsonMapper.readTree(Contracts.DIR.resolve("fixtures/bbox.json").toFile());
        List<java.nio.file.Path> fixtures = fixtureFiles();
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
