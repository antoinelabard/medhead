package com.medhead.recommendation.adapters.in.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.medhead.recommendation.support.KeycloakSupport;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Le client de charge {@code medhead-load-test} n'existe qu'avec le profil {@code load} (AD-10, epic R5) : le realm
 * versionné ne le contient pas, et une pile qui n'a importé que ce realm refuse la demande {@code client_credentials}.
 * Ajouté depuis sa définition versionnée ({@code infra/keycloak/medhead-load-test.json}), il délivre un jeton de
 * 30 min, audience {@code medhead-api}, rôle {@code emergency-dispatcher}, émetteur public ; l'ajout relancé ne crée
 * pas de doublon.
 */
class LoadTestClientOnlyWithLoadProfileTest {

    private static final Path KEYCLOAK_DIR = Path.of(System.getProperty("medhead.infra.dir", "../../infra"), "keycloak");
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void theVersionedRealmHasNoLoadTestClientNorServiceAccount() throws Exception {
        JsonNode realm = json.readTree(Files.readString(KEYCLOAK_DIR.resolve("medhead-realm.json")));

        assertThat(realm.get("clients").findValuesAsString("clientId")).doesNotContain("medhead-load-test");
        assertThat(realm.get("users").findValuesAsString("username"))
                .doesNotContain("service-account-medhead-load-test");
        assertThat(Files.readString(KEYCLOAK_DIR.resolve("medhead-realm.json")))
                .doesNotContain("MEDHEAD_KEYCLOAK_LOAD_TEST_SECRET");
    }

    @Test
    void clientCredentialsAreRefusedWhenOnlyTheRealmIsImported() {
        HttpResponse<String> response = KeycloakSupport.loadTestTokenWithRealmOnly();

        assertThat(response.statusCode()).as(response.body()).isBetween(400, 499);
        assertThat(response.body()).doesNotContain("access_token");
        assertThat(KeycloakSupport.loadTestClientsWithRealmOnly()).as("client absent, pas seulement autre secret")
                .isZero();
    }

    @Test
    void theVersionedDefinitionGivesAThirtyMinuteDispatcherTokenWithoutDuplicates() {
        KeycloakSupport.ensureLoadTestClient();
        assertLoadTestToken();

        KeycloakSupport.applyLoadTestDefinition();
        assertLoadTestToken();
        assertThat(KeycloakSupport.loadTestClientCount()).isEqualTo(1);
    }

    private void assertLoadTestToken() {
        String token = KeycloakSupport.clientToken("medhead-load-test", KeycloakSupport.LOAD_TEST_SECRET);

        JsonNode claims = json.readTree(Base64.getUrlDecoder().decode(token.split("\\.")[1]));
        assertThat(claims.get("exp").asLong() - claims.get("iat").asLong()).isEqualTo(1800);
        assertThat(claims.get("iss").asString()).isEqualTo(KeycloakSupport.ISSUER);
        assertThat(claims.get("aud").toString()).contains("medhead-api");
        assertThat(claims.get("realm_access").get("roles").toString()).contains("emergency-dispatcher");
    }
}
