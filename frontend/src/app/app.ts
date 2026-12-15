import { Component, inject, signal } from '@angular/core';
import { OidcSecurityService } from 'angular-auth-oidc-client';
import { RecommendationSearch } from './recommendation/recommendation-search';

type Session = 'checking' | 'authenticated' | 'error';

/**
 * Page unique : la session Keycloak est vérifiée au démarrage (retour de connexion compris) ; sans session,
 * l'utilisateur est envoyé vers la connexion du realm `medhead`, puis revient sur la page (R3).
 */
@Component({
  selector: 'app-root',
  imports: [RecommendationSearch],
  template: `
    <main>
      <h1>MedHead</h1>
      @switch (session()) {
        @case ('checking') {
          <p>Connexion…</p>
        }
        @case ('error') {
          <p role="alert">La connexion a échoué. Rechargez la page.</p>
        }
        @case ('authenticated') {
          <app-recommendation-search />
        }
      }
    </main>
  `,
  styleUrl: './app.css',
})
export class App {
  protected readonly session = signal<Session>('checking');

  constructor() {
    const oidc = inject(OidcSecurityService);
    oidc.checkAuth().subscribe({
      next: ({ isAuthenticated, errorMessage }) => {
        if (isAuthenticated) {
          this.session.set('authenticated');
        } else if (errorMessage) {
          // Un retour de connexion refusé ne relance pas la connexion : pas de boucle de redirections.
          this.session.set('error');
        } else {
          oidc.authorize();
        }
      },
      error: () => this.session.set('error'),
    });
  }
}
