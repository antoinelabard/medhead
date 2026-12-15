import { TestBed } from '@angular/core/testing';
import { signal } from '@angular/core';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { LoginResponse, OidcSecurityService, UserDataResult } from 'angular-auth-oidc-client';
import { BehaviorSubject, Observable, of, throwError } from 'rxjs';
import { provideApi } from './api/generated';
import { App } from './app';
import { sessionInterceptor } from './session/session';

describe('App', () => {
  let oidc: {
    checkAuth: () => Observable<Partial<LoginResponse>>;
    authorize: ReturnType<typeof vi.fn>;
    logoff: ReturnType<typeof vi.fn>;
    logoffLocal: ReturnType<typeof vi.fn>;
    getEndSessionUrl: ReturnType<typeof vi.fn>;
    isAuthenticated$: BehaviorSubject<{ isAuthenticated: boolean }>;
    userData: ReturnType<typeof signal<UserDataResult>>;
  };

  function render(checkAuth: Observable<Partial<LoginResponse>>, userData: unknown = null) {
    oidc = {
      checkAuth: () => checkAuth,
      authorize: vi.fn(),
      logoff: vi.fn(() => of(null)),
      logoffLocal: vi.fn(),
      getEndSessionUrl: vi.fn(() => of('https://localhost/auth/logout')),
      isAuthenticated$: new BehaviorSubject<{ isAuthenticated: boolean }>({
        isAuthenticated: false,
      }),
      userData: signal<UserDataResult>({ userData, allUserData: [] }),
    };
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([sessionInterceptor])),
        provideHttpClientTesting(),
        provideApi(''),
        { provide: OidcSecurityService, useValue: oidc },
      ],
    });
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    return { fixture, element: fixture.nativeElement as HTMLElement };
  }

  function button(element: HTMLElement, name: string): HTMLButtonElement | undefined {
    return [...element.querySelectorAll('button')].find((b) => b.textContent?.trim() === name);
  }

  beforeEach(() => sessionStorage.clear());
  afterEach(() => window.history.replaceState(null, '', '/'));

  it('affiche le formulaire de recherche une fois connecté', () => {
    const { element } = render(of({ isAuthenticated: true }));

    expect(element.querySelector('h1')?.textContent).toBe('MedHead');
    expect(element.querySelector('app-recommendation-search')).not.toBeNull();
    expect(oidc.authorize).not.toHaveBeenCalled();
    TestBed.inject(HttpTestingController).expectOne('/api/v1/specialties').flush([]);
  });

  it("affiche dans l'en-tête le nom de la personne connectée et « Se déconnecter »", () => {
    const { element } = render(of({ isAuthenticated: true }), {
      given_name: 'Intervenant',
      family_name: 'Démonstration',
      preferred_username: 'dispatcher',
    });

    const header = element.querySelector('header')!;
    expect(header.textContent).toContain('Intervenant Démonstration');
    expect(button(header, 'Se déconnecter')).toBeDefined();
    TestBed.inject(HttpTestingController).expectOne('/api/v1/specialties').flush([]);
  });

  it("affiche l'identifiant de connexion quand le nom manque", () => {
    const { element } = render(of({ isAuthenticated: true }), { preferred_username: 'dispatcher' });

    expect(element.querySelector('header')?.textContent).toContain('dispatcher');
    TestBed.inject(HttpTestingController).expectOne('/api/v1/specialties').flush([]);
  });

  it('« Se déconnecter » ferme la session et retire le formulaire', () => {
    const { fixture, element } = render(of({ isAuthenticated: true }), {
      preferred_username: 'dispatcher',
    });
    TestBed.inject(HttpTestingController).expectOne('/api/v1/specialties').flush([]);

    button(element, 'Se déconnecter')!.click();
    fixture.detectChanges();

    expect(oidc.logoff).toHaveBeenCalledOnce();
    expect(element.querySelector('app-recommendation-search')).toBeNull();
    expect(button(element, 'Se déconnecter')).toBeUndefined();
    expect(element.textContent).toContain('Déconnexion…');
  });

  it('lance la connexion sans session, sans afficher le formulaire ni le nom', () => {
    const { element } = render(of({ isAuthenticated: false }));

    expect(oidc.authorize).toHaveBeenCalledOnce();
    expect(element.querySelector('app-recommendation-search')).toBeNull();
    expect(button(element, 'Se déconnecter')).toBeUndefined();
    expect(element.textContent).toContain('Connexion…');
    TestBed.inject(HttpTestingController).expectNone('/api/v1/specialties');
  });

  it("401 de l'API : le formulaire disparaît, retour à la connexion", () => {
    const { fixture, element } = render(of({ isAuthenticated: true }));
    oidc.isAuthenticated$.next({ isAuthenticated: true });
    const backend = TestBed.inject(HttpTestingController);

    backend
      .expectOne('/api/v1/specialties')
      .flush(null, { status: 401, statusText: 'Unauthorized' });
    fixture.detectChanges();

    expect(oidc.authorize).toHaveBeenCalledOnce();
    expect(element.querySelector('app-recommendation-search')).toBeNull();
    expect(element.textContent).toContain('Connexion…');
  });

  it('retour de connexion en erreur : « connexion impossible » et « Réessayer », sans relancer', () => {
    window.history.replaceState(null, '', '/?error=access_denied&state=abc');
    const { fixture, element } = render(of({ isAuthenticated: false }));

    expect(oidc.authorize).not.toHaveBeenCalled();
    expect(element.querySelector('[role="alert"]')?.textContent?.trim()).toBe(
      'Connexion impossible.',
    );

    button(element, 'Réessayer')!.click();
    fixture.detectChanges();

    expect(oidc.authorize).toHaveBeenCalledOnce();
    expect(element.textContent).toContain('Connexion…');
  });

  it('affiche un message quand la vérification de session échoue', () => {
    const { element } = render(throwError(() => new Error('Keycloak injoignable')));

    expect(oidc.authorize).not.toHaveBeenCalled();
    expect(element.querySelector('[role="alert"]')).not.toBeNull();
    expect(element.querySelector('app-recommendation-search')).toBeNull();
  });
});
