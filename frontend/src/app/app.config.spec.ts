import { TestBed } from '@angular/core/testing';
import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import {
  AbstractSecurityStorage,
  authInterceptor,
  ConfigurationService,
} from 'angular-auth-oidc-client';
import { Router } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { OidcSecurityService } from 'angular-auth-oidc-client';
import { appConfig, authConfig } from './app.config';

describe('authConfig', () => {
  it("déduit l'émetteur et les retours de l'origine de la page", () => {
    const config = authConfig('https://medhead.example:8443');

    expect(config.authority).toBe('https://medhead.example:8443/auth/realms/medhead');
    expect(config.redirectUrl).toBe('https://medhead.example:8443');
    expect(config.postLogoutRedirectUri).toBe('https://medhead.example:8443');
  });

  it('utilise le client public medhead-frontend en Authorization Code avec PKCE', () => {
    const config = authConfig('https://localhost');

    expect(config.clientId).toBe('medhead-frontend');
    expect(config.responseType).toBe('code');
    expect(config.scope).toBe('openid');
    expect(config.disablePkce).toBeFalsy();
    expect(config.secureRoutes).toEqual(['/api/']);
  });

  it("renouvelle le jeton en silence par le jeton de rafraîchissement, sans iframe, avant l'expiration", () => {
    const config = authConfig('https://localhost');

    expect(config.silentRenew).toBe(true);
    expect(config.useRefreshToken).toBe(true);
    expect(config.silentRenewUrl).toBeUndefined();
    expect(config.renewTimeBeforeTokenExpiresInSeconds).toBe(30);
  });
});

describe("intercepteur d'authentification", () => {
  let http: HttpClient;
  let backend: HttpTestingController;

  beforeEach(() => {
    const config = { ...authConfig('https://localhost'), configId: 'medhead' };
    const stored = JSON.stringify({ authzData: 'jeton', authnResult: { id_token: 'id' } });
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor()])),
        provideHttpClientTesting(),
        {
          provide: ConfigurationService,
          useValue: { hasAtLeastOneConfig: () => true, getAllConfigurations: () => [config] },
        },
        {
          provide: AbstractSecurityStorage,
          useValue: { read: (key: string) => (key === 'medhead' ? stored : null), write: () => {} },
        },
      ],
    });
    http = TestBed.inject(HttpClient);
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => backend.verify());

  it("ajoute le jeton aux appels à l'API de la page", () => {
    http.post('/api/v1/recommendations', {}).subscribe();

    const request = backend.expectOne('/api/v1/recommendations').request;
    expect(request.headers.get('Authorization')).toBe('Bearer jeton');
  });

  it.each([
    'https://autre.example/api/v1/recommendations',
    '//autre.example/api/v1/recommendations',
    '/auth/realms/medhead/protocol/openid-connect/token',
    '/index.html',
  ])("n'ajoute pas le jeton à %s", (url) => {
    http.get(url).subscribe();

    expect(backend.expectOne(url).request.headers.has('Authorization')).toBe(false);
  });
});

describe('appConfig', () => {
  it("câble la bibliothèque, le routeur et l'intercepteur : le jeton part avec les appels à l'API", async () => {
    const stored = JSON.stringify({ authzData: 'jeton', authnResult: { id_token: 'id' } });
    TestBed.configureTestingModule({
      providers: [
        ...appConfig.providers,
        provideHttpClientTesting(),
        {
          provide: AbstractSecurityStorage,
          useValue: { read: () => stored, write: () => {}, remove: () => {}, clear: () => {} },
        },
      ],
    });

    // La bibliothèque enregistre sa configuration au premier checkAuth, comme au démarrage de la page.
    await firstValueFrom(TestBed.inject(ConfigurationService).getOpenIDConfigurations());
    expect(TestBed.inject(OidcSecurityService)).toBeTruthy();
    expect(TestBed.inject(Router)).toBeTruthy();
    TestBed.inject(HttpClient).post('/api/v1/recommendations', {}).subscribe();
    const request =
      TestBed.inject(HttpTestingController).expectOne('/api/v1/recommendations').request;
    expect(request.headers.get('Authorization')).toBe('Bearer jeton');
  });
});
