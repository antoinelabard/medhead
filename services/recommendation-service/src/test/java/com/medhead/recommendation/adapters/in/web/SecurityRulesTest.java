package com.medhead.recommendation.adapters.in.web;

import static com.medhead.recommendation.support.Dispatcher.dispatcher;
import static com.medhead.recommendation.support.Dispatcher.withRealmRoles;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.medhead.recommendation.application.UpdateLocalView;
import com.medhead.recommendation.domain.GeoPoint;
import com.medhead.recommendation.domain.HospitalCapacity;
import com.medhead.recommendation.domain.HospitalProfile;
import com.medhead.recommendation.support.IntegrationTest;
import com.medhead.recommendation.support.StateEventPublisher;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Règles d'accès (AD-10) avec des jetons simulés : la recommandation exige le rôle, les spécialités restent publiques.
 */
@SpringBootTest
@AutoConfigureMockMvc
class SecurityRulesTest extends IntegrationTest {

    private static final String BODY = """
            {"specialty":"sport-and-exercise-medicine","latitude":51.4310,"longitude":-0.2510}""";
    private static final UUID HOSPITAL = UUID.randomUUID();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UpdateLocalView updateLocalView;

    /** Un hôpital d'une spécialité qu'aucun autre test n'utilise : la réponse ne dépend pas des autres tests. */
    @BeforeEach
    void seedAHospital() {
        long version = StateEventPublisher.nextVersion();
        updateLocalView.profileChanged(new HospitalProfile(HOSPITAL, version, "Hôpital du test des règles",
                new GeoPoint(51.4300, -0.2500), Set.of("sport-and-exercise-medicine")));
        updateLocalView.capacityChanged(new HospitalCapacity(HOSPITAL, version, 1));
    }

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void recommendationWithoutTokenIsA401ProblemWithABearerChallenge() throws Exception {
        String body = mockMvc.perform(post("/api/v1/recommendations").contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andReturn().getResponse().getContentAsString();

        JsonNode problem = jsonMapper.readTree(body);
        assertThat(problem.get("status").asInt()).isEqualTo(401);
        assertThat(problem.get("instance").asString()).isEqualTo("/api/v1/recommendations");
    }

    @Test
    void recommendationWithoutTheDispatcherRoleIsA403Problem() throws Exception {
        String body = mockMvc.perform(post("/api/v1/recommendations").with(withRealmRoles("offline_access"))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andReturn().getResponse().getContentAsString();

        assertThat(jsonMapper.readTree(body).get("status").asInt()).isEqualTo(403);
    }

    @Test
    void recommendationWithTheDispatcherRoleIsServed() throws Exception {
        mockMvc.perform(post("/api/v1/recommendations").with(dispatcher())
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk());
    }

    @Test
    void anyOtherApiRouteRequiresAToken() throws Exception {
        mockMvc.perform(get("/api/v1/not-yet-written")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/not-yet-written").with(withRealmRoles("offline_access")))
                .andExpect(status().isForbidden());
    }

    @Test
    void anInvalidTokenDoesNotBlockThePublicSpecialties() throws Exception {
        mockMvc.perform(get("/api/v1/specialties").header("Authorization", "Bearer expired-or-garbage"))
                .andExpect(status().isOk());
    }

    @Test
    void specialtiesStayPublic() throws Exception {
        mockMvc.perform(get("/api/v1/specialties")).andExpect(status().isOk());
    }
}
