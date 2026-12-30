package com.medhead.recommendation.adapters.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.medhead.recommendation.support.IntegrationTest;
import com.medhead.recommendation.support.KeycloakSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Un jeton correctement signé par le realm {@code medhead}, avec l'audience et le rôle, est refusé si son émetteur
 * n'est pas celui que le service attend : l'émetteur est bien vérifié, pas seulement la signature (AD-10).
 */
@SpringBootTest
@AutoConfigureMockMvc
class WrongIssuerTest extends IntegrationTest {

    @DynamicPropertySource
    static void jwtProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri",
                () -> "https://another-host.medhead.test/auth/realms/medhead");
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", KeycloakSupport::jwkSetUri);
    }

    @Autowired
    private MockMvc mockMvc;

    @Test
    void validlySignedTokenFromAnotherIssuerIsUnauthorized() throws Exception {
        KeycloakSupport.ensureLoadTestClient();
        String token = KeycloakSupport.clientToken("medhead-load-test", KeycloakSupport.LOAD_TEST_SECRET);

        int status = mockMvc.perform(post("/api/v1/recommendations").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"specialty\":\"cardiology\",\"latitude\":51.499,\"longitude\":-0.119}"))
                .andReturn().getResponse().getStatus();

        assertThat(status).isEqualTo(401);
    }
}
