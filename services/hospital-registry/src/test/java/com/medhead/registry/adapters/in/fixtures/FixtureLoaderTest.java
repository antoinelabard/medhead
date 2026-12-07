package com.medhead.registry.adapters.in.fixtures;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.medhead.registry.domain.Hospital;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import tools.jackson.databind.json.JsonMapper;

class FixtureLoaderTest {

    private final List<List<Hospital>> imports = new ArrayList<>();

    private FixtureLoader loader(String... fixtures) {
        List<Resource> resources = new ArrayList<>();
        for (String fixture : fixtures) {
            resources.add(new ByteArrayResource(fixture.getBytes(StandardCharsets.UTF_8)));
        }
        return new FixtureLoader(hospitals -> {
            imports.add(hospitals);
            return hospitals.size();
        }, new FixturesProperties(resources), JsonMapper.builder().build());
    }

    @Test
    void importsAllConfiguredFixturesInOneCall() {
        loader("""
                [{"code":"a","name":"A","latitude":51.5,"longitude":-0.1,"availableBeds":1,"specialties":["cardiology"]}]
                """, """
                [{"code":"b","name":"B","latitude":51.5,"longitude":-0.1,"availableBeds":0,"specialties":["immunology"]}]
                """).run(new DefaultApplicationArguments());

        assertThat(imports).singleElement().satisfies(h -> assertThat(h).extracting(Hospital::code).containsExactly("a", "b"));
    }

    @Test
    void invalidFixtureStopsStartupBeforeAnyImport() {
        FixtureLoader loader = loader("""
                [{"code":"a","name":"A","latitude":51.5,"longitude":-0.1,"availableBeds":1,"specialties":["cardiology"]}]
                """, """
                [{"code":"broken","name":"B","latitude":51.5,"longitude":-0.1,"availableBeds":-1,"specialties":["cardiology"]}]
                """);

        assertThatIllegalArgumentException().isThrownBy(() -> loader.run(new DefaultApplicationArguments()))
                .withMessageContaining("broken");
        assertThat(imports).isEmpty();
    }

    @Test
    void misspelledOrMissingFieldIsRejectedInsteadOfDefaultingToZero() {
        FixtureLoader misspelled = loader("""
                [{"code":"a","name":"A","latitude":51.5,"longitude":-0.1,"beds":3,"specialties":["cardiology"]}]
                """);
        FixtureLoader missing = loader("""
                [{"code":"a","name":"A","latitude":51.5,"longitude":-0.1,"specialties":["cardiology"]}]
                """);

        assertThatIllegalArgumentException().isThrownBy(() -> misspelled.run(new DefaultApplicationArguments()))
                .withMessageContaining("Invalid hospital fixtures");
        assertThatIllegalArgumentException().isThrownBy(() -> missing.run(new DefaultApplicationArguments()))
                .withMessageContaining("Invalid hospital fixtures");
        assertThat(imports).isEmpty();
    }

    @Test
    void malformedJsonNamesTheFixture() {
        FixtureLoader loader = loader("[{\"code\":");

        assertThatIllegalArgumentException().isThrownBy(() -> loader.run(new DefaultApplicationArguments()))
                .withMessageContaining("Invalid hospital fixtures").withMessageContaining("Byte array resource");
        assertThat(imports).isEmpty();
    }

    @Test
    void noFixtureConfiguredImportsNothing() {
        loader().run(new DefaultApplicationArguments());

        assertThat(imports).isEmpty();
    }
}
