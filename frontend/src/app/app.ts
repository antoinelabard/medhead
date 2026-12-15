import { Component, inject } from '@angular/core';
import { RecommendationSearch } from './recommendation/recommendation-search';
import { Session } from './session/session';

/**
 * Page unique : la session Keycloak est vérifiée au démarrage (retour de connexion compris) ; sans session,
 * l'utilisateur est envoyé vers la connexion du realm `medhead`, puis revient sur la page (R3). L'en-tête dit qui
 * est connecté et offre la déconnexion.
 */
@Component({
  selector: 'app-root',
  imports: [RecommendationSearch],
  template: `
    <header>
      <h1>MedHead</h1>
      @if (session.status() === 'authenticated') {
        <p class="user">
          @if (session.userName(); as name) {
            <span>{{ name }}</span>
          }
          <button type="button" (click)="session.logout()">Se déconnecter</button>
        </p>
      }
    </header>
    <main>
      @switch (session.status()) {
        @case ('checking') {
          <p>Connexion…</p>
        }
        @case ('leaving') {
          <p>Déconnexion…</p>
        }
        @case ('failed') {
          <p role="alert">Connexion impossible.</p>
          <button type="button" (click)="session.retry()">Réessayer</button>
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
  protected readonly session = inject(Session);

  constructor() {
    this.session.start();
  }
}
