package com.medhead.recommendation.adapters.in.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.medhead.recommendation.support.KeycloakSupport;
import org.junit.jupiter.api.Test;

/**
 * Protection contre les essais de mots de passe répétés du realm versionné {@code infra/keycloak/medhead-realm.json}
 * (rétrospective de l'epic, F8) : verrouillage temporaire après 5 échecs. Utilisateur et client propres au test.
 */
class KeycloakBruteForceTest {

    private static final String CLIENT = "brute-force-test";
    private static final String USER = "brute-force-test-user";
    private static final String PASSWORD = "bon-mot-de-passe";

    @Test
    void fiveWrongPasswordsLockTheAccountTemporarily() throws InterruptedException {
        KeycloakSupport.ensurePasswordUser(CLIENT, USER, PASSWORD);
        assertThat(KeycloakSupport.passwordGrantStatus(CLIENT, USER, PASSWORD)).isEqualTo(200);

        for (int attempt = 1; attempt <= 5; attempt++) {
            // Plus d'une seconde entre deux essais : sinon le contrôle de connexion rapide de Keycloak (deux échecs
            // à moins de 1 s) verrouille dès le deuxième, et le seuil de 5 ne serait pas prouvé.
            Thread.sleep(1_100);
            assertThat(KeycloakSupport.passwordGrantStatus(CLIENT, USER, "mauvais-" + attempt)).isNotEqualTo(200);
            assertThat(KeycloakSupport.bruteForceStatus(USER).get("disabled").asBoolean())
                    .as("verrouillé après %d échec(s)", attempt).isEqualTo(attempt == 5);
        }

        // Verrouillé : même le bon mot de passe est refusé.
        assertThat(KeycloakSupport.passwordGrantStatus(CLIENT, USER, PASSWORD)).isNotEqualTo(200);
    }
}
