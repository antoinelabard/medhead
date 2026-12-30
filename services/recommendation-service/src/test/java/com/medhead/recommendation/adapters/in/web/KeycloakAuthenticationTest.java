package com.medhead.recommendation.adapters.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.medhead.recommendation.application.UpdateLocalView;
import com.medhead.recommendation.domain.GeoPoint;
import com.medhead.recommendation.domain.HospitalCapacity;
import com.medhead.recommendation.domain.HospitalProfile;
import com.medhead.recommendation.support.IntegrationTest;
import com.medhead.recommendation.support.KeycloakSupport;
import com.medhead.recommendation.support.StateEventPublisher;
import java.util.Base64;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Authentification de bout en bout avec Keycloak et le realm versionné (AD-10) : jetons réellement signés,
 * émetteur public distinct de l'adresse des clés, audience {@code medhead-api} et rôle {@code emergency-dispatcher}.
 * L'hôpital de ce test a une spécialité qu'aucun autre test n'utilise.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class KeycloakAuthenticationTest extends IntegrationTest {

    private static final UUID HOSPITAL = UUID.randomUUID();

    @DynamicPropertySource
    static void jwtProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> KeycloakSupport.ISSUER);
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", KeycloakSupport::jwkSetUri);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UpdateLocalView updateLocalView;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @BeforeAll
    static void createClients() {
        KeycloakSupport.ensureLoadTestClient();
        KeycloakSupport.ensureServiceClient("no-role", "no-role-secret", true, false);
        KeycloakSupport.ensureServiceClient("no-audience", "no-audience-secret", false, true);
    }

    @BeforeEach
    void seedAHospital() {
        long version = StateEventPublisher.nextVersion();
        updateLocalView.profileChanged(new HospitalProfile(HOSPITAL, version, "Hôpital du test d'authentification",
                new GeoPoint(51.4500, -0.2000), Set.of("palliative-medicine")));
        updateLocalView.capacityChanged(new HospitalCapacity(HOSPITAL, version, 2));
    }

    private int recommend(String authorization) throws Exception {
        var request = post("/api/v1/recommendations").contentType(MediaType.APPLICATION_JSON)
                .content("{\"specialty\":\"palliative-medicine\",\"latitude\":51.4510,\"longitude\":-0.1990}");
        if (authorization != null) {
            request.header("Authorization", authorization);
        }
        return mockMvc.perform(request).andReturn().getResponse().getStatus();
    }

    @Test
    void loadTestClientTokenCarriesThePublicIssuerAndGetsARecommendation(CapturedOutput output) throws Exception {
        String token = KeycloakSupport.clientToken("medhead-load-test", KeycloakSupport.LOAD_TEST_SECRET);

        JsonNode claims = jsonMapper.readTree(Base64.getUrlDecoder().decode(token.split("\\.")[1]));
        assertThat(claims.get("iss").asString()).isEqualTo(KeycloakSupport.ISSUER);
        assertThat(recommend("Bearer " + token)).isEqualTo(200);
        assertThat(output).as("aucun jeton dans les journaux").doesNotContain(token).doesNotContain("eyJ");
    }

    @Test
    void tokenWithoutTheDispatcherRoleIsForbidden() throws Exception {
        assertThat(recommend("Bearer " + KeycloakSupport.clientToken("no-role", "no-role-secret"))).isEqualTo(403);
    }

    @Test
    void tokenWithoutTheMedheadApiAudienceIsUnauthorized() throws Exception {
        String token = KeycloakSupport.clientToken("no-audience", "no-audience-secret");

        JsonNode claims = jsonMapper.readTree(Base64.getUrlDecoder().decode(token.split("\\.")[1]));
        assertThat(claims.get("realm_access").get("roles").toString()).contains("emergency-dispatcher");
        assertThat(recommend("Bearer " + token)).isEqualTo(401);
    }

    @Test
    void missingMalformedOrForeignTokensAreUnauthorized(CapturedOutput output) throws Exception {
        String masterToken = KeycloakSupport.masterAdminToken();

        assertThat(recommend(null)).isEqualTo(401);
        assertThat(recommend("Bearer not-a-jwt")).isEqualTo(401);
        assertThat(recommend("Bearer " + masterToken)).as("autre realm : autres clés").isEqualTo(401);
        assertThat(output).doesNotContain(masterToken);
    }

    @Test
    void anInvalidTokenIsIgnoredOnThePublicSpecialties() throws Exception {
        assertThat(mockMvc.perform(get("/api/v1/specialties").header("Authorization", "Bearer not-a-jwt"))
                .andReturn().getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void publicClientCannotUseDirectPasswordGrant() {
        assertThat(KeycloakSupport.passwordGrantStatus("medhead-frontend", "dispatcher",
                KeycloakSupport.DISPATCHER_PASSWORD)).isEqualTo(400);
    }
}
