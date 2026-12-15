import { TestBed } from '@angular/core/testing';
import { signal } from '@angular/core';
import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import {
  AuthenticatedResult,
  EventTypes,
  LoginResponse,
  OidcSecurityService,
  PublicEventsService,
  UserDataResult,
} from 'angular-auth-oidc-client';
import { BehaviorSubject, Observable, of, throwError } from 'rxjs';
import { displayName, Session, sessionInterceptor } from './session';

describe('displayName', () => {
  it('affiche le prénom et le nom', () => {
    expect(
      displayName({
        given_name: 'Intervenant',
        family_name: 'Démonstration',
        preferred_username: 'dispatcher',
      }),
    ).toBe('Intervenant Démonstration');
  });

  it('garde la partie connue du nom', () => {
    expect(displayName({ family_name: 'Démonstration', preferred_username: 'dispatcher' })).toBe(
      'Démonstration',
    );
  });

  it("se rabat sur l'identifiant de connexion", () => {
    expect(displayName({ given_name: ' ', preferred_username: 'dispatcher' })).toBe('dispatcher');
  });

  it('reste vide sans information', () => {
    expect(displayName(null)).toBe('');
  });
});

describe('Session', () => {
  let oidc: {
    checkAuth: ReturnType<typeof vi.fn>;
    authorize: ReturnType<typeof vi.fn>;
    logoff: ReturnType<typeof vi.fn>;
    logoffLocal: ReturnType<typeof vi.fn>;
    getEndSessionUrl: ReturnType<typeof vi.fn>;
    isAuthenticated$: BehaviorSubject<AuthenticatedResult>;
    userData: ReturnType<typeof signal<UserDataResult>>;
  };

  function setUp(checkAuth: Observable<Partial<LoginResponse>>) {
    oidc = {
      checkAuth: vi.fn(() => checkAuth),
      authorize: vi.fn(),
      logoff: vi.fn(() => of(null)),
      logoffLocal: vi.fn(),
      getEndSessionUrl: vi.fn(() =>
        of('https://localhost/auth/realms/medhead/protocol/openid-connect/logout'),
      ),
      isAuthenticated$: new BehaviorSubject<AuthenticatedResult>({
        isAuthenticated: false,
        allConfigsAuthenticated: [],
      }),
      userData: signal<UserDataResult>({ userData: null, allUserData: [] }),
    };
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([sessionInterceptor])),
        provideHttpClientTesting(),
        { provide: OidcSecurityService, useValue: oidc },
      ],
    });
    return TestBed.inject(Session);
  }

  /** Session ouverte, comme après `checkAuth` : la bibliothèque publie aussi l'état authentifié. */
  function connected(): Session {
    const session = setUp(of({ isAuthenticated: true }));
    session.start();
    oidc.isAuthenticated$.next({ isAuthenticated: true, allConfigsAuthenticated: [] });
    return session;
  }

  beforeEach(() => sessionStorage.clear());
  afterEach(() => window.history.replaceState(null, '', '/'));

  it('est authentifiée quand la session est valide', () => {
    const session = connected();

    expect(session.status()).toBe('authenticated');
    expect(oidc.authorize).not.toHaveBeenCalled();
  });

  it('expose le nom de la personne connectée', () => {
    const session = connected();
    oidc.userData.set({
      userData: { given_name: 'Intervenant', family_name: 'Démonstration' },
      allUserData: [],
    });

    expect(session.userName()).toBe('Intervenant Démonstration');
  });

  it('renvoie vers la connexion sans session', () => {
    const session = setUp(of({ isAuthenticated: false }));
    session.start();

    expect(session.status()).toBe('checking');
    expect(oidc.authorize).toHaveBeenCalledOnce();
  });

  describe('retour de connexion en échec', () => {
    it.each([
      ['erreur rendue par Keycloak', '/?error=access_denied&state=abc'],
      ['erreur sans state', '/?error=temporarily_unavailable'],
      ['code périmé ou rejoué', '/?code=ancien&state=perime'],
    ])('%s : message, adresse nettoyée, pas de nouvelle connexion', (_, url) => {
      window.history.replaceState(null, '', url);
      const session = setUp(of({ isAuthenticated: false }));
      session.start();

      expect(session.status()).toBe('failed');
      expect(oidc.authorize).not.toHaveBeenCalled();
      expect(window.location.search).toBe('');
    });

    it("message quand la bibliothèque signale l'erreur", () => {
      const session = setUp(of({ isAuthenticated: false, errorMessage: 'state invalide' }));
      session.start();

      expect(session.status()).toBe('failed');
      expect(oidc.authorize).not.toHaveBeenCalled();
    });

    it('message quand la vérification de session échoue', () => {
      window.history.replaceState(null, '', '/?code=x&state=inconnu');
      const session = setUp(
        throwError(() => new Error('could not find matching config for state')),
      );
      session.start();

      expect(session.status()).toBe('failed');
      expect(window.location.search).toBe('');
    });

    it('« Réessayer » relance une connexion neuve, sans recharger le retour en échec', () => {
      window.history.replaceState(null, '', '/?error=access_denied&state=abc');
      const session = setUp(of({ isAuthenticated: false }));
      session.start();

      session.retry();

      expect(session.status()).toBe('checking');
      expect(oidc.authorize).toHaveBeenCalledOnce();
    });
  });

  it('message quand Keycloak est injoignable pendant la connexion', () => {
    const session = setUp(of({ isAuthenticated: false }));
    session.start();

    TestBed.inject(PublicEventsService).fireEvent(EventTypes.ConfigLoadingFailed, null);

    expect(session.status()).toBe('failed');
  });

  it("ignore l'échec de configuration une fois connectée", () => {
    const session = connected();

    TestBed.inject(PublicEventsService).fireEvent(EventTypes.ConfigLoadingFailed, null);

    expect(session.status()).toBe('authenticated');
  });

  describe('session perdue', () => {
    it('renouvellement en échec (réseau) : retour à la connexion sans attendre un 401', () => {
      const session = connected();

      TestBed.inject(PublicEventsService).fireEvent(EventTypes.SilentRenewFailed, null);

      expect(session.status()).toBe('checking');
      expect(oidc.authorize).toHaveBeenCalledOnce();
    });

    it('renouvellement impossible : session locale effacée, retour à la connexion', () => {
      const session = connected();

      // La bibliothèque efface la session quand Keycloak refuse le jeton de rafraîchissement.
      oidc.isAuthenticated$.next({ isAuthenticated: false, allConfigsAuthenticated: [] });

      expect(session.status()).toBe('checking');
      expect(oidc.logoffLocal).toHaveBeenCalled();
      expect(oidc.authorize).toHaveBeenCalledOnce();
    });

    it('401 sur l’API : retour à la connexion', () => {
      const session = connected();
      const failure = vi.fn();

      TestBed.inject(HttpClient).post('/api/v1/recommendations', {}).subscribe({ error: failure });
      TestBed.inject(HttpTestingController)
        .expectOne('/api/v1/recommendations')
        .flush(null, { status: 401, statusText: 'Unauthorized' });

      expect(failure).toHaveBeenCalled();
      expect(session.status()).toBe('checking');
      expect(oidc.logoffLocal).toHaveBeenCalled();
      expect(oidc.authorize).toHaveBeenCalledOnce();
    });

    it('plusieurs 401 simultanés : une seule redirection', () => {
      connected();
      const http = TestBed.inject(HttpClient);
      http.get('/api/v1/specialties').subscribe({ error: () => {} });
      http.post('/api/v1/recommendations', {}).subscribe({ error: () => {} });
      const backend = TestBed.inject(HttpTestingController);

      backend
        .expectOne('/api/v1/specialties')
        .flush(null, { status: 401, statusText: 'Unauthorized' });
      backend
        .expectOne('/api/v1/recommendations')
        .flush(null, { status: 401, statusText: 'Unauthorized' });

      expect(oidc.authorize).toHaveBeenCalledOnce();
    });

    it('401 juste après une reconnexion : message au lieu de boucler', () => {
      sessionStorage.setItem('medhead.reconnecting', 'true');
      const session = connected();

      TestBed.inject(HttpClient)
        .get('/api/v1/specialties')
        .subscribe({ error: () => {} });
      TestBed.inject(HttpTestingController)
        .expectOne('/api/v1/specialties')
        .flush(null, { status: 401, statusText: 'Unauthorized' });

      expect(session.status()).toBe('failed');
      expect(oidc.authorize).not.toHaveBeenCalled();
      expect(oidc.logoffLocal).toHaveBeenCalled();
    });

    it('une réponse acceptée de l’API confirme la reconnexion', () => {
      sessionStorage.setItem('medhead.reconnecting', 'true');
      connected();

      TestBed.inject(HttpClient).get('/api/v1/specialties').subscribe();
      TestBed.inject(HttpTestingController).expectOne('/api/v1/specialties').flush([]);

      expect(sessionStorage.getItem('medhead.reconnecting')).toBeNull();
    });

    it('un refus métier de l’API confirme aussi la session', () => {
      sessionStorage.setItem('medhead.reconnecting', 'true');
      const session = connected();

      TestBed.inject(HttpClient)
        .post('/api/v1/recommendations', {})
        .subscribe({ error: () => {} });
      TestBed.inject(HttpTestingController)
        .expectOne('/api/v1/recommendations')
        .flush(null, { status: 422, statusText: 'Unprocessable Content' });

      expect(session.status()).toBe('authenticated');
      expect(sessionStorage.getItem('medhead.reconnecting')).toBeNull();
    });

    it("un 401 hors de l'API ne touche pas à la session", () => {
      const session = connected();

      TestBed.inject(HttpClient)
        .get('/auth/realms/medhead/protocol/openid-connect/userinfo')
        .subscribe({ error: () => {} });
      TestBed.inject(HttpTestingController)
        .expectOne('/auth/realms/medhead/protocol/openid-connect/userinfo')
        .flush(null, { status: 401, statusText: 'Unauthorized' });

      expect(session.status()).toBe('authenticated');
      expect(oidc.authorize).not.toHaveBeenCalled();
    });
  });

  describe('déconnexion', () => {
    it('ferme la session Keycloak : la bibliothèque part vers la fin de session, retour sur la page', () => {
      const session = connected();
      oidc.logoff.mockImplementation(() => {
        // La bibliothèque redirige vers Keycloak, puis efface la session locale.
        oidc.isAuthenticated$.next({ isAuthenticated: false, allConfigsAuthenticated: [] });
        return of(null);
      });

      session.logout();

      expect(oidc.logoff).toHaveBeenCalledOnce();
      expect(session.status()).toBe('leaving');
      // La déconnexion n'est pas prise pour une session perdue : aucune connexion relancée.
      expect(oidc.authorize).not.toHaveBeenCalled();
    });

    it('sans point de fin de session connu : déconnexion locale, puis connexion redemandée', () => {
      const session = connected();
      oidc.getEndSessionUrl.mockReturnValue(of(null));

      session.logout();

      expect(oidc.logoff).not.toHaveBeenCalled();
      expect(oidc.logoffLocal).toHaveBeenCalled();
      expect(oidc.authorize).toHaveBeenCalledOnce();
      expect(session.status()).toBe('checking');
    });
  });
});
