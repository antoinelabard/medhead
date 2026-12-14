package com.medhead.recommendation.bdd;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static com.medhead.recommendation.support.Dispatcher.dispatcher;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.medhead.recommendation.domain.CandidateHospital;
import com.medhead.recommendation.domain.GeoPoint;
import com.medhead.recommendation.domain.LocalHospitalView;
import com.medhead.recommendation.support.StateEventPublisher;
import com.medhead.recommendation.support.TopicReader;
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
    private GeoPoint emergency;

    @Étantdonné("les hôpitaux du jeu {string}")
    public void lesHopitauxDuJeu(String fixture) {
        Set<UUID> published;
        try (StateEventPublisher publisher = new StateEventPublisher(bootstrapServers)) {
            published = Set.copyOf(publisher.publishFixture(fixture));
        }
        await().atMost(Duration.ofSeconds(20)).until(() -> view.candidates().stream()
                .map(CandidateHospital::hospitalId).filter(published::contains).count() == published.size());
    }

    @Quand("une urgence en {string} est signalée aux coordonnées {string}")
    public void uneUrgenceEstSignaleeAuxCoordonnees(String specialty, String coordinates) throws Exception {
        String[] latLon = coordinates.split(",");
        request(specialty, Double.parseDouble(latLon[0].strip()), Double.parseDouble(latLon[1].strip()));
    }

    @Quand("une urgence en {string} est signalée près de l'hôpital {string}")
    public void uneUrgenceEstSignaleePres(String specialty, String hospitalName) throws Exception {
        CandidateHospital hospital = view.candidates().stream().filter(h -> h.name().equals(hospitalName))
                .findFirst().orElseThrow();
        // Quelques centaines de mètres au nord-est de l'hôpital.
        request(specialty, hospital.location().latitude() + 0.002, hospital.location().longitude() + 0.002);
    }

    private void request(String specialty, double latitude, double longitude) throws Exception {
        emergency = new GeoPoint(latitude, longitude);
        Map<String, Object> request = Map.of("specialty", specialty, "latitude", latitude, "longitude", longitude);
        response = mockMvc.perform(post("/api/v1/recommendations").with(dispatcher()).contentType(MediaType.APPLICATION_JSON)
                .content(jsonMapper.writeValueAsString(request))).andReturn().getResponse();
    }

    @Alors("la demande est refusée pour le motif {string}")
    public void laDemandeEstRefusee(String code) throws Exception {
        assertThat(response.getStatus()).isEqualTo(422);
        assertThat(body().get("type").asString()).isEqualTo("urn:medhead:problem:" + code);
    }

    @Et("la raison donnée est {string}")
    public void laRaisonDonneeEst(String reason) throws Exception {
        assertThat(body().get("reason").asString()).isEqualTo(reason);
    }

    @Alors("l'hôpital {string} est recommandé")
    public void lHopitalEstRecommande(String hospitalName) throws Exception {
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(body().at("/hospital/name").asString()).isEqualTo(hospitalName);
    }

    @Et("une demande de réservation de lit est publiée pour cette recommandation")
    public void uneDemandeDeReservationEstPubliee() throws Exception {
        JsonNode recommendation = body();
        assertThat(recommendation.get("reservation").asString()).isEqualTo("requested");
        String recommendationId = recommendation.get("recommendationId").asString();
        String hospitalId = recommendation.at("/hospital/hospitalId").asString();
        await().atMost(Duration.ofSeconds(10)).until(() -> TopicReader.readAll(bootstrapServers,
                        "medhead.beds.bed-reservation-requested.v1").stream()
                .anyMatch(r -> r.key().equals(hospitalId) && r.value().contains(recommendationId)));
    }

    @Et("la recommandation suit la distance routière")
    public void laRecommandationSuitLaDistanceRoutiere() throws Exception {
        assertThat(body().get("degraded").asBoolean()).isFalse();
    }

    @Et("l'hôpital {string} est plus proche à vol d'oiseau que l'hôpital recommandé")
    public void lHopitalEstPlusProcheAVolDOiseau(String closerByCrow) throws Exception {
        CandidateHospital closer = view.candidates().stream().filter(h -> h.name().equals(closerByCrow))
                .findFirst().orElseThrow();
        JsonNode recommended = body().get("hospital");
        double recommendedCrow = emergency.distanceMetersTo(new GeoPoint(
                recommended.get("latitude").asDouble(), recommended.get("longitude").asDouble()));
        assertThat(emergency.distanceMetersTo(closer.location())).isLessThan(recommendedCrow);
    }

    private JsonNode body() throws Exception {
        return jsonMapper.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }

}
