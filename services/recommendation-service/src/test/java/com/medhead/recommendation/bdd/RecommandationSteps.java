package com.medhead.recommendation.bdd;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.medhead.recommendation.domain.CandidateHospital;
import com.medhead.recommendation.domain.LocalHospitalView;
import com.medhead.recommendation.support.StateEventPublisher;
import io.cucumber.java.fr.Alors;
import io.cucumber.java.fr.Et;
import io.cucumber.java.fr.Quand;
import io.cucumber.java.fr.Étantdonné;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Étapes des scénarios de recommandation. Les états d'hôpitaux sont publiés sur Kafka comme le ferait
 * {@code hospital-registry}, puis la recommandation est demandée par l'API REST.
 */
public class RecommandationSteps {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private LocalHospitalView view;

    @Value("${spring.kafka.bootstrap-servers}")
    private String bootstrapServers;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private MockHttpServletResponse response;

    @Étantdonné("les hôpitaux du jeu {string}")
    public void lesHopitauxDuJeu(String fixture) {
        try (StateEventPublisher publisher = new StateEventPublisher(bootstrapServers)) {
            publisher.publishFixture(fixture);
        }
        Set<UUID> scenario = Set.of(StateEventPublisher.hospitalId("fred-brooks"),
                StateEventPublisher.hospitalId("julia-crusher"), StateEventPublisher.hospitalId("beverly-bashir"));
        await().atMost(Duration.ofSeconds(20)).until(() -> view.candidates().stream()
                .map(CandidateHospital::hospitalId).filter(scenario::contains).count() == scenario.size());
    }

    @Quand("une urgence en {string} est signalée près de l'hôpital {string}")
    public void uneUrgenceEstSignaleePres(String specialty, String hospitalName) throws Exception {
        CandidateHospital hospital = view.candidates().stream().filter(h -> h.name().equals(hospitalName))
                .findFirst().orElseThrow();
        // Quelques centaines de mètres au nord-est de l'hôpital.
        Map<String, Object> request = Map.of("specialty", specialty,
                "latitude", hospital.location().latitude() + 0.002,
                "longitude", hospital.location().longitude() + 0.002);
        response = mockMvc.perform(post("/api/v1/recommendations").contentType(MediaType.APPLICATION_JSON)
                .content(jsonMapper.writeValueAsString(request))).andReturn().getResponse();
    }

    @Alors("l'hôpital {string} est recommandé")
    public void lHopitalEstRecommande(String hospitalName) throws Exception {
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(body().at("/hospital/name").asString()).isEqualTo(hospitalName);
    }

    @Et("la recommandation est estimée à vol d'oiseau")
    public void laRecommandationEstEstimeeAVolDOiseau() throws Exception {
        assertThat(body().get("degraded").asBoolean()).isTrue();
    }

    private JsonNode body() throws Exception {
        return jsonMapper.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }

}
