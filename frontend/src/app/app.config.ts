import { ApplicationConfig, provideBrowserGlobalErrorListeners } from '@angular/core';
import { provideHttpClient, withFetch, withInterceptors } from '@angular/common/http';
import { provideRouter } from '@angular/router';
import { authInterceptor, OpenIdConfiguration, provideAuth } from 'angular-auth-oidc-client';
import { provideApi } from './api/generated';

/** Seuls les appels à l'API, servie par la même origine, portent le jeton. */
export const API_ROUTES = ['/api/'];

/**
 * Configuration OIDC de la page (AD-10, AD-11) : client public `medhead-frontend`, Authorization Code + PKCE S256.
 * L'émetteur est déduit de l'origine de la page, servie par `edge` comme Keycloak : la même image `frontend`
 * vaut pour toute URL publique (`MEDHEAD_PUBLIC_URL`).
 */
export function authConfig(origin: string): OpenIdConfiguration {
  return {
    authority: `${origin}/auth/realms/medhead`,
    clientId: 'medhead-frontend',
    redirectUrl: origin,
    postLogoutRedirectUri: origin,
    scope: 'openid',
    responseType: 'code',
    secureRoutes: API_ROUTES,
  };
}

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    // La bibliothèque OIDC revient sur la page par le routeur après la connexion ; la page n'a pas d'autre route.
    provideRouter([]),
    provideAuth({ config: authConfig(window.location.origin) }),
    provideHttpClient(withFetch(), withInterceptors([authInterceptor()])),
    // Les chemins du contrat sont absolus (/api/v1/…) : l'API est servie par la même origine, via edge.
    provideApi(''),
  ],
};
