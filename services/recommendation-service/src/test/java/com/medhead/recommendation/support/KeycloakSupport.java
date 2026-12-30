package com.medhead.recommendation.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.stream.Collectors;
import org.testcontainers.containers.BindMode;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Keycloak réel pour les tests d'authentification (AD-10), avec le realm versionné
 * {@code infra/keycloak/medhead-realm.json}, démarré une fois pour la suite. L'émetteur des jetons est une URL
 * publique fictive, différente de l'adresse où le service lit les clés, comme derrière edge. Un compte
 * d'administration, propre à ce conteneur de test, permet de créer des clients aux propriétés choisies, et d'ajouter
 * le client de charge {@code medhead-load-test} depuis sa définition versionnée
 * {@code infra/keycloak/medhead-load-test.json}, comme le fait le profil {@code load} ({@link #ensureLoadTestClient()}).
 */
public final class KeycloakSupport {

    public static final String PUBLIC_URL = "https://public.medhead.test";
    public static final String ISSUER = PUBLIC_URL + "/auth/realms/medhead";
    public static final String LOAD_TEST_SECRET = "test-load-secret";
    public static final String DISPATCHER_PASSWORD = "test-dispatcher-password";

    private static final Path INFRA_KEYCLOAK = Path.of(System.getProperty("medhead.infra.dir", "../../infra"),
            "keycloak");
    private static final Path REALM = INFRA_KEYCLOAK.resolve("medhead-realm.json");
    private static final Path LOAD_TEST_DEFINITION = INFRA_KEYCLOAK.resolve("medhead-load-test.json");
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final GenericContainer<?> KEYCLOAK = new GenericContainer<>("quay.io/keycloak/keycloak:26.8.2")
            .withFileSystemBind(REALM.toAbsolutePath().toString(), "/opt/keycloak/data/import/medhead-realm.json",
                    BindMode.READ_ONLY)
            .withEnv("KC_HTTP_RELATIVE_PATH", "/auth")
            .withEnv("KC_HOSTNAME", PUBLIC_URL + "/auth")
            .withEnv("KC_HOSTNAME_BACKCHANNEL_DYNAMIC", "true")
            .withEnv("MEDHEAD_PUBLIC_URL", PUBLIC_URL)
            .withEnv("MEDHEAD_KEYCLOAK_DISPATCHER_PASSWORD", DISPATCHER_PASSWORD)
            .withEnv("KC_BOOTSTRAP_ADMIN_USERNAME", "admin")
            .withEnv("KC_BOOTSTRAP_ADMIN_PASSWORD", "admin")
            .withCommand("start-dev", "--import-realm")
            .withExposedPorts(8080)
            .waitingFor(Wait.forHttp("/auth/realms/medhead").forStatusCode(200)
                    .withStartupTimeout(Duration.ofMinutes(3)));

    /**
     * Réponse à une demande {@code client_credentials} pour {@code medhead-load-test}, faite au démarrage, quand seul
     * le realm versionné est importé : avant tout {@link #ensureLoadTestClient()} de la suite.
     */
    private static final HttpResponse<String> LOAD_TEST_TOKEN_WITH_REALM_ONLY;

    /** Nombre de clients {@code medhead-load-test} au même instant : seul le realm versionné importé. */
    private static final int LOAD_TEST_CLIENTS_WITH_REALM_ONLY;

    private static boolean loadTestClientApplied;

    static {
        KEYCLOAK.start();
        LOAD_TEST_TOKEN_WITH_REALM_ONLY = clientCredentials("medhead-load-test", LOAD_TEST_SECRET);
        LOAD_TEST_CLIENTS_WITH_REALM_ONLY = loadTestClientCount();
    }

    private KeycloakSupport() {
    }

    /** Adresse interne de Keycloak, celle où le service lit les clés. */
    public static String internalUrl() {
        return "http://" + KEYCLOAK.getHost() + ":" + KEYCLOAK.getMappedPort(8080) + "/auth";
    }

    public static String jwkSetUri() {
        return internalUrl() + "/realms/medhead/protocol/openid-connect/certs";
    }

    /** Jeton {@code client_credentials} d'un client du realm {@code medhead}. */
    public static String clientToken(String clientId, String secret) {
        HttpResponse<String> response = clientCredentials(clientId, secret);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return JSON.readTree(response.body()).get("access_token").asString();
    }

    /** Demande {@code client_credentials} brute, sans vérification de la réponse. */
    private static HttpResponse<String> clientCredentials(String clientId, String secret) {
        return postForm(internalUrl() + "/realms/medhead/protocol/openid-connect/token", Map.of(
                "grant_type", "client_credentials", "client_id", clientId, "client_secret", secret));
    }

    /** Statut et corps de la demande de jeton {@code medhead-load-test} faite quand seul le realm était importé. */
    public static HttpResponse<String> loadTestTokenWithRealmOnly() {
        return LOAD_TEST_TOKEN_WITH_REALM_ONLY;
    }

    /** Nombre de clients {@code medhead-load-test} relevé quand seul le realm était importé. */
    public static int loadTestClientsWithRealmOnly() {
        return LOAD_TEST_CLIENTS_WITH_REALM_ONLY;
    }

    /**
     * Ajoute le client de charge {@code medhead-load-test} et son compte de service, comme le service ponctuel
     * {@code keycloak-load-test-client} du profil {@code load} : import partiel de la définition versionnée
     * {@code infra/keycloak/medhead-load-test.json} (sans secret, {@code ifResourceExists=OVERWRITE}), secret
     * {@link #LOAD_TEST_SECRET} ajouté au moment de l'import. Une fois par suite.
     */
    public static synchronized void ensureLoadTestClient() {
        if (!loadTestClientApplied) {
            applyLoadTestDefinition();
        }
    }

    /** Applique la définition versionnée du client de charge, même déjà présent (relance du service ponctuel). */
    public static synchronized void applyLoadTestDefinition() {
        ObjectNode definition;
        try {
            definition = (ObjectNode) JSON.readTree(Files.readString(LOAD_TEST_DEFINITION));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        assertThat(definition.get("ifResourceExists").asString()).isEqualTo("OVERWRITE");
        assertThat(definition.get("clients")).hasSize(1);
        ObjectNode client = (ObjectNode) definition.get("clients").get(0);
        assertThat(client.has("secret")).as("définition versionnée sans secret (AD-14)").isFalse();
        client.put("secret", LOAD_TEST_SECRET);
        HttpResponse<String> imported = send(masterAdminToken(), "POST",
                internalUrl() + "/admin/realms/medhead/partialImport", JSON.writeValueAsString(definition));
        assertThat(imported.statusCode()).as(imported.body()).isEqualTo(200);
        loadTestClientApplied = true;
    }

    /** Nombre de clients {@code medhead-load-test} et de comptes de service associés dans le realm {@code medhead}. */
    public static int loadTestClientCount() {
        String admin = masterAdminToken();
        String base = internalUrl() + "/admin/realms/medhead";
        int clients = JSON.readTree(send(admin, "GET", base + "/clients?clientId=medhead-load-test", null).body()).size();
        int users = JSON.readTree(send(admin, "GET",
                base + "/users?exact=true&username=service-account-medhead-load-test", null).body()).size();
        assertThat(users).as("comptes de service").isEqualTo(clients);
        return clients;
    }

    /** Jeton d'administration du realm {@code master} : autre émetteur, autres clés. */
    public static String masterAdminToken() {
        return post(internalUrl() + "/realms/master/protocol/openid-connect/token", Map.of(
                "grant_type", "password", "client_id", "admin-cli", "username", "admin", "password", "admin"))
                .get("access_token").asString();
    }

    /**
     * Crée, s'il n'existe pas, un client confidentiel à compte de service dans le realm {@code medhead}.
     *
     * @param withAudience   ajoute l'audience {@code medhead-api} aux jetons
     * @param withDispatcher donne le rôle {@code emergency-dispatcher} au compte de service
     */
    public static synchronized void ensureServiceClient(String clientId, String secret, boolean withAudience,
                                                        boolean withDispatcher) {
        String admin = masterAdminToken();
        String base = internalUrl() + "/admin/realms/medhead";
        JsonNode existing = JSON.readTree(send(admin, "GET", base + "/clients?clientId=" + clientId, null).body());
        if (!existing.isEmpty()) {
            return;
        }
        String mappers = withAudience ? """
                ,"protocolMappers":[{"name":"audience medhead-api","protocol":"openid-connect",
                  "protocolMapper":"oidc-audience-mapper",
                  "config":{"included.custom.audience":"medhead-api","access.token.claim":"true"}}]""" : "";
        HttpResponse<String> created = send(admin, "POST", base + "/clients", """
                {"clientId":"%s","publicClient":false,"secret":"%s","serviceAccountsEnabled":true,
                 "standardFlowEnabled":false%s}""".formatted(clientId, secret, mappers));
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        if (withDispatcher) {
            String id = JSON.readTree(send(admin, "GET", base + "/clients?clientId=" + clientId, null).body())
                    .get(0).get("id").asString();
            String user = JSON.readTree(send(admin, "GET", base + "/clients/" + id + "/service-account-user", null)
                    .body()).get("id").asString();
            String role = send(admin, "GET", base + "/roles/emergency-dispatcher", null).body();
            HttpResponse<String> mapped = send(admin, "POST", base + "/users/" + user + "/role-mappings/realm",
                    "[" + role + "]");
            assertThat(mapped.statusCode()).as(mapped.body()).isEqualTo(204);
        }
    }

    /**
     * Crée, s'ils n'existent pas, un client public à mot de passe direct et un utilisateur sans rôle dans le realm
     * {@code medhead}, propres au test : les essais de mots de passe ne touchent pas l'utilisateur {@code dispatcher}.
     */
    public static synchronized void ensurePasswordUser(String clientId, String username, String password) {
        String admin = masterAdminToken();
        String base = internalUrl() + "/admin/realms/medhead";
        if (JSON.readTree(send(admin, "GET", base + "/clients?clientId=" + clientId, null).body()).isEmpty()) {
            HttpResponse<String> client = send(admin, "POST", base + "/clients", """
                    {"clientId":"%s","publicClient":true,"directAccessGrantsEnabled":true,
                     "standardFlowEnabled":false}""".formatted(clientId));
            assertThat(client.statusCode()).as(client.body()).isEqualTo(201);
        }
        if (JSON.readTree(send(admin, "GET", base + "/users?exact=true&username=" + username, null).body()).isEmpty()) {
            HttpResponse<String> user = send(admin, "POST", base + "/users", """
                    {"username":"%s","enabled":true,"email":"%s@medhead.invalid","emailVerified":true,
                     "firstName":"Essai","lastName":"Verrouillage",
                     "credentials":[{"type":"password","value":"%s","temporary":false}]}"""
                    .formatted(username, username, password));
            assertThat(user.statusCode()).as(user.body()).isEqualTo(201);
        }
    }

    /** État de la protection contre la force brute pour un utilisateur du realm {@code medhead}. */
    public static JsonNode bruteForceStatus(String username) {
        String admin = masterAdminToken();
        String base = internalUrl() + "/admin/realms/medhead";
        String id = JSON.readTree(send(admin, "GET", base + "/users?exact=true&username=" + username, null).body())
                .get(0).get("id").asString();
        return JSON.readTree(send(admin, "GET", base + "/attack-detection/brute-force/users/" + id, null).body());
    }

    private static JsonNode post(String url, Map<String, String> fields) {
        HttpResponse<String> response = postForm(url, fields);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return JSON.readTree(response.body());
    }

    private static HttpResponse<String> postForm(String url, Map<String, String> fields) {
        String body = fields.entrySet().stream()
                .map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
        return exchange(HttpRequest.newBuilder(URI.create(url))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build());
    }

    /** Requête de mot de passe direct ; renvoie le statut HTTP. */
    public static int passwordGrantStatus(String clientId, String username, String password) {
        return exchange(HttpRequest.newBuilder(URI.create(internalUrl()
                        + "/realms/medhead/protocol/openid-connect/token"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString("grant_type=password&client_id=" + clientId
                        + "&username=" + username + "&password=" + password)).build()).statusCode();
    }

    private static HttpResponse<String> send(String bearer, String method, String url, String json) {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url)).header("Authorization", "Bearer " + bearer);
        if (json == null) {
            request.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            request.header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(json));
        }
        return exchange(request.build());
    }

    private static HttpResponse<String> exchange(HttpRequest request) {
        try {
            return HTTP.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
