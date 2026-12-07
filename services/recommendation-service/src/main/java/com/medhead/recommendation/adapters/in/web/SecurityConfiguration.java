package com.medhead.recommendation.adapters.in.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import tools.jackson.databind.json.JsonMapper;

/**
 * Autorisation de l'API (AD-10) : toute route {@code /api/**} exige un jeton émis par le realm {@code medhead},
 * pour l'audience {@code medhead-api}, portant le rôle de realm {@code emergency-dispatcher} ; seule la liste des
 * spécialités, données de référence non sensibles, est publique, et un jeton y est ignoré (même périmé). Une route
 * d'API ajoutée plus tard est donc protégée par défaut. Les refus sont des Problem Details : 401 sans jeton valide,
 * 403 sans le rôle. Sans session ni CSRF : chaque requête porte son jeton.
 */
@Configuration(proxyBeanMethods = false)
class SecurityConfiguration {

    static final String DISPATCHER_ROLE = "emergency-dispatcher";

    @Bean
    SecurityFilterChain apiSecurity(HttpSecurity http, JsonMapper jsonMapper) throws Exception {
        http.sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(csrf -> csrf.disable())
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(PUBLIC_API).permitAll()
                        .requestMatchers("/api/**").hasRole(DISPATCHER_ROLE)
                        // Hors API (page d'erreur, Actuator sur son propre port) : pas de jeton.
                        .anyRequest().permitAll())
                .oauth2ResourceServer(oauth2 -> oauth2
                        .bearerTokenResolver(protectedRoutesOnly())
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(realmRolesConverter()))
                        .authenticationEntryPoint((request, response, e) -> problem(request, response, jsonMapper,
                                HttpStatus.UNAUTHORIZED, "Authentification requise",
                                "Un jeton d'accès valide est requis.", "Bearer"))
                        .accessDeniedHandler((request, response, e) -> problem(request, response, jsonMapper,
                                HttpStatus.FORBIDDEN, "Accès refusé",
                                "Le rôle emergency-dispatcher est requis.", "Bearer error=\"insufficient_scope\"")))
                .httpBasic(basic -> basic.disable())
                .formLogin(form -> form.disable());
        return http.build();
    }

    /** Routes d'API publiques : un jeton y est ignoré, jamais refusé. */
    private static final RequestMatcher PUBLIC_API =
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/api/v1/specialties");

    /** Ne lit le jeton que sur les routes protégées : un jeton périmé n'empêche pas d'obtenir les spécialités. */
    static BearerTokenResolver protectedRoutesOnly() {
        DefaultBearerTokenResolver resolver = new DefaultBearerTokenResolver();
        return request -> PUBLIC_API.matches(request) || !request.getRequestURI().startsWith("/api/")
                ? null : resolver.resolve(request);
    }

    /** Rôles de realm Keycloak ({@code realm_access.roles}) en autorités {@code ROLE_*}. */
    static JwtAuthenticationConverter realmRolesConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(SecurityConfiguration::realmRoles);
        return converter;
    }

    private static Collection<GrantedAuthority> realmRoles(Jwt jwt) {
        Object realmAccess = jwt.getClaims().get("realm_access");
        if (!(realmAccess instanceof Map<?, ?> access) || !(access.get("roles") instanceof List<?> roles)) {
            return List.of();
        }
        return roles.stream().filter(String.class::isInstance)
                .map(role -> (GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + role))
                .toList();
    }

    private static void problem(HttpServletRequest request, HttpServletResponse response, JsonMapper jsonMapper,
                                HttpStatus status, String title, String detail, String challenge) throws IOException {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        problem.setInstance(URI.create(request.getRequestURI()));
        response.setStatus(status.value());
        response.setHeader("WWW-Authenticate", challenge);
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        jsonMapper.writeValue(response.getOutputStream(), problem);
    }
}
