package com.medhead.recommendation.adapters.in.web;

import static com.medhead.recommendation.support.Dispatcher.dispatcher;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.medhead.recommendation.application.UpdateLocalView;
import com.medhead.recommendation.domain.GeoPoint;
import com.medhead.recommendation.domain.HospitalCapacity;
import com.medhead.recommendation.domain.HospitalProfile;
import com.medhead.recommendation.support.Contracts;
import com.medhead.recommendation.support.IntegrationTest;
import com.medhead.recommendation.support.StateEventPublisher;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.nio.file.Files;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.dataformat.yaml.YAMLMapper;

/**
 * Réponses réelles de {@code POST /api/v1/recommendations} vérifiées contre le contrat OpenAPI (AD-12), avec un OSRM
 * réel. Les hôpitaux de ce test ont une spécialité qu'aucun autre test n'utilise, pour ne pas dépendre des autres
 * tests qui partagent la copie.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class RecommendationsApiContractTest extends IntegrationTest {

    private static final String PATH = "/api/v1/recommendations";
    private static final UUID NEAR = UUID.randomUUID();
    private static final UUID FAR = UUID.randomUUID();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UpdateLocalView updateLocalView;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @BeforeEach
    void seedTheLocalView() {
        long version = StateEventPublisher.nextVersion();
        updateLocalView.profileChanged(new HospitalProfile(NEAR, version, "Hôpital du test proche",
                new GeoPoint(51.5560, -0.2795), Set.of("geriatric-medicine")));
        updateLocalView.capacityChanged(new HospitalCapacity(NEAR, version, 4));
        updateLocalView.profileChanged(new HospitalProfile(FAR, version, "Hôpital du test lointain",
                new GeoPoint(51.6000, -0.3500), Set.of("geriatric-medicine")));
        updateLocalView.capacityChanged(new HospitalCapacity(FAR, version, 9));
    }

    private String request(String specialty, Object latitude, Object longitude) {
        return """
                {"specialty":"%s","latitude":%s,"longitude":%s}""".formatted(specialty, latitude, longitude);
    }

    @Test
    void recommendsTheClosestHospitalInTheContractShape() throws Exception {
        String body = mockMvc.perform(post(PATH).with(dispatcher()).contentType(MediaType.APPLICATION_JSON)
                        .content(request("geriatric-medicine", 51.5580, -0.2770)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn().getResponse().getContentAsString();

        JsonNode response = jsonMapper.readTree(body);
        assertThat(schema("/paths/~1api~1v1~1recommendations/post/responses/200/content/application~1json/schema")
                .validate(response)).isEmpty();
        assertThat(response.at("/hospital/hospitalId").asString()).isEqualTo(NEAR.toString());
        assertThat(response.at("/hospital/availableBeds").asInt()).isEqualTo(4);
        assertThat(response.get("degraded").asBoolean()).isFalse();
        assertThat(response.get("distanceMeters").asLong()).isBetween(1L, 3_000L);
    }

    private JsonNode refusal(String specialty, double latitude, double longitude) throws Exception {
        String body = mockMvc.perform(post(PATH).with(dispatcher()).contentType(MediaType.APPLICATION_JSON)
                        .content(request(specialty, latitude, longitude)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andReturn().getResponse().getContentAsString();
        JsonNode problem = jsonMapper.readTree(body);
        assertThat(schema("/components/schemas/ProblemDetail").validate(problem)).isEmpty();
        assertThat(problem.get("status").asInt()).isEqualTo(422);
        return problem;
    }

    @Test
    void noSuitableHospitalIsA422ProblemDetailWithItsReason() throws Exception {
        JsonNode problem = refusal("paediatric-cardiology", 51.5580, -0.2770);

        assertThat(problem.get("type").asString()).isEqualTo("urn:medhead:problem:no-hospital-available");
        assertThat(problem.get("reason").asString()).isEqualTo("specialty-not-offered");
    }

    @Test
    void specialtyOutsideTheNhsReferenceIsA422UnknownSpecialty() throws Exception {
        JsonNode problem = refusal("made-up-specialty", 51.5580, -0.2770);

        assertThat(problem.get("type").asString()).isEqualTo("urn:medhead:problem:unknown-specialty");
        assertThat(problem.has("reason")).isFalse();
    }

    @Test
    void locationOutsideTheServiceAreaIsA422LocationOutOfArea() throws Exception {
        JsonNode problem = refusal("geriatric-medicine", 48.8566, 2.3522);

        assertThat(problem.get("type").asString()).isEqualTo("urn:medhead:problem:location-out-of-area");
        assertThat(problem.get("detail").asString()).doesNotContain("48.85").doesNotContain("2.35");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"specialty\":\"cardiology\",\"latitude\":91.5,\"longitude\":-0.1}",
            "{\"specialty\":\"cardiology\",\"latitude\":51.5,\"longitude\":-180.5}",
            "{\"specialty\":\"cardiology\",\"latitude\":51.5}",
            "{\"specialty\":\"Cardiology\",\"latitude\":51.5,\"longitude\":-0.1}",
            "{\"latitude\":51.5,\"longitude\":-0.1}",
            "not json"})
    void invalidRequestIsA400ProblemDetail(String invalid) throws Exception {
        String body = mockMvc.perform(post(PATH).with(dispatcher()).contentType(MediaType.APPLICATION_JSON).content(invalid))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andReturn().getResponse().getContentAsString();

        assertThat(schema("/components/schemas/ProblemDetail").validate(jsonMapper.readTree(body))).isEmpty();
    }

    @Test
    void neitherCoordinatesNorSpecialtyAreLogged(CapturedOutput output) throws Exception {
        mockMvc.perform(post(PATH).with(dispatcher()).contentType(MediaType.APPLICATION_JSON)
                .content(request("geriatric-medicine", 10.0123, 10.0456)));
        mockMvc.perform(post(PATH).with(dispatcher()).contentType(MediaType.APPLICATION_JSON)
                .content(request("geriatric-medicine", 97.0789, 10.0456)));
        mockMvc.perform(post(PATH).with(dispatcher()).contentType(MediaType.APPLICATION_JSON)
                .content(request("Geriatric-Medicine-Typo", 10.0123, 10.0456)));
        mockMvc.perform(post(PATH).with(dispatcher()).contentType(MediaType.APPLICATION_JSON)
                .content(request("paediatric-cardiology", 51.5123, -0.1456)));
        mockMvc.perform(post(PATH).with(dispatcher()).contentType(MediaType.APPLICATION_JSON)
                .content(request("made-up-specialty", 51.5123, -0.1456)));

        assertThat(output).doesNotContain("10.0123").doesNotContain("10.0456").doesNotContain("97.0789")
                .doesNotContain("51.5123").doesNotContain("-0.1456").doesNotContain("made-up-specialty")
                .doesNotContain("geriatric-medicine").doesNotContain("Geriatric-Medicine-Typo")
                .doesNotContain("paediatric-cardiology");
    }

    /** Schéma pointé dans le contrat, avec ses {@code components} pour résoudre les références. */
    private Schema schema(String pointer) throws Exception {
        JsonNode contract = YAMLMapper.builder().build()
                .readTree(Files.readString(Contracts.DIR.resolve("openapi/medhead-api.yaml")));
        ObjectNode root = jsonMapper.createObjectNode();
        root.put("$schema", "https://json-schema.org/draft/2020-12/schema");
        root.setAll((ObjectNode) contract.at(pointer).deepCopy());
        root.set("components", contract.get("components"));
        return SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12).getSchema(root);
    }
}
