import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { LoginResponse, OidcSecurityService } from 'angular-auth-oidc-client';
import { Observable, of, throwError } from 'rxjs';
import { provideApi } from './api/generated';
import { App } from './app';

describe('App', () => {
  let authorize: ReturnType<typeof vi.fn>;

  function render(checkAuth: Observable<Partial<LoginResponse>>) {
    authorize = vi.fn();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideApi(''),
        { provide: OidcSecurityService, useValue: { checkAuth: () => checkAuth, authorize } },
      ],
    });
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('affiche le formulaire de recherche une fois connecté', () => {
    const element = render(of({ isAuthenticated: true }));

    expect(element.querySelector('h1')?.textContent).toBe('MedHead');
    expect(element.querySelector('app-recommendation-search')).not.toBeNull();
    expect(authorize).not.toHaveBeenCalled();
    TestBed.inject(HttpTestingController).expectOne('/api/v1/specialties').flush([]);
  });

  it('lance la connexion sans session, sans afficher le formulaire', () => {
    const element = render(of({ isAuthenticated: false }));

    expect(authorize).toHaveBeenCalledOnce();
    expect(element.querySelector('app-recommendation-search')).toBeNull();
    expect(element.textContent).toContain('Connexion…');
    TestBed.inject(HttpTestingController).expectNone('/api/v1/specialties');
  });

  it('affiche un message sans relancer la connexion quand le retour de connexion échoue', () => {
    const element = render(of({ isAuthenticated: false, errorMessage: 'state invalide' }));

    expect(authorize).not.toHaveBeenCalled();
    expect(element.querySelector('[role="alert"]')?.textContent?.trim()).toBe(
      'La connexion a échoué. Rechargez la page.',
    );
  });

  it('affiche un message quand la vérification de session échoue', () => {
    const element = render(throwError(() => new Error('Keycloak injoignable')));

    expect(authorize).not.toHaveBeenCalled();
    expect(element.querySelector('[role="alert"]')).not.toBeNull();
    expect(element.querySelector('app-recommendation-search')).toBeNull();
  });
});
