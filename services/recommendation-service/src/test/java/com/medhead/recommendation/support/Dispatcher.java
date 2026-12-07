package com.medhead.recommendation.support;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * Jetons simulés pour MockMvc. Ils ne passent ni par le décodage ni par la conversion des rôles de l'application :
 * l'autorité {@code ROLE_*} est posée ici, comme la produit la conversion de {@code realm_access.roles}. Le décodage
 * réel et la conversion sont couverts par {@code KeycloakAuthenticationTest}.
 */
public final class Dispatcher {

    private Dispatcher() {
    }

    /** Jeton d'un intervenant d'urgence : rôle de realm {@code emergency-dispatcher}. */
    public static RequestPostProcessor dispatcher() {
        return withRealmRoles("emergency-dispatcher");
    }

    /** Jeton portant les seuls rôles de realm donnés, à la manière de Keycloak ({@code realm_access.roles}). */
    public static RequestPostProcessor withRealmRoles(String... roles) {
        return jwt().jwt(token -> token.claim("realm_access", Map.of("roles", List.of(roles)))
                        .audience(List.of("medhead-api")))
                .authorities(Arrays.stream(roles)
                        .map(role -> (GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + role)).toList());
    }
}
