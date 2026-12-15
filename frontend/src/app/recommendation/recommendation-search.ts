import { Component, DestroyRef, inject, signal } from '@angular/core';
import { Subscription } from 'rxjs';
import { Recommendation, RecommendationsService } from '../api/generated';
import { SpecialtyList } from '../specialties/specialty-list';

type State =
  | { readonly status: 'idle' }
  | { readonly status: 'loading' }
  | { readonly status: 'found'; readonly recommendation: Recommendation }
  | { readonly status: 'error' };

const KILOMETERS = new Intl.NumberFormat('fr-FR', {
  minimumFractionDigits: 1,
  maximumFractionDigits: 1,
});

/** Distance en kilomètres, arrondie à 0,1. */
export function formatKilometers(meters: number): string {
  return `${KILOMETERS.format(meters / 1000)} km`;
}

/**
 * Formulaire de recherche : spécialité, latitude et longitude, envoyées dans le corps de
 * `POST /api/v1/recommendations` (AD-12). Rien n'est conservé hors de la mémoire de la page (R3).
 */
@Component({
  selector: 'app-recommendation-search',
  imports: [SpecialtyList],
  template: `
    <!-- method="post" : sans le gestionnaire Angular, le navigateur ne mettrait jamais la saisie dans l'URL (R3). -->
    <form method="post" (submit)="search($event)">
      <app-specialty-list [(selected)]="specialty" />
      <p>
        <label for="latitude">Latitude</label>
        <input
          id="latitude"
          name="latitude"
          type="number"
          step="any"
          (input)="latitude.set(valueOf($event))"
        />
      </p>
      <p>
        <label for="longitude">Longitude</label>
        <input
          id="longitude"
          name="longitude"
          type="number"
          step="any"
          (input)="longitude.set(valueOf($event))"
        />
      </p>
      <button type="submit" [disabled]="state().status === 'loading'">Rechercher</button>
    </form>

    @switch (state().status) {
      @case ('loading') {
        <p role="status">Recherche en cours…</p>
      }
      @case ('error') {
        <p role="alert">La recherche a échoué. Réessayez.</p>
      }
      @case ('found') {
        @if (recommendation(); as recommendation) {
          <section aria-label="Hôpital recommandé" aria-live="polite">
            <h2>{{ recommendation.hospital.name }}</h2>
            <p>Distance : {{ kilometers(recommendation.distanceMeters) }}</p>
            @if (recommendation.degraded) {
              <p class="degraded">distance estimée à vol d'oiseau</p>
            }
            <p>Lits disponibles : {{ recommendation.hospital.availableBeds }}</p>
            @if (recommendation.reservation === 'not-requested') {
              <p class="reservation">aucune réservation de lit n'a pu être demandée</p>
            }
          </section>
        }
      }
    }
  `,
})
export class RecommendationSearch {
  protected readonly specialty = signal('');
  protected readonly latitude = signal('');
  protected readonly longitude = signal('');
  protected readonly state = signal<State>({ status: 'idle' });
  protected readonly kilometers = formatKilometers;

  private readonly recommendations = inject(RecommendationsService);
  private pending?: Subscription;

  constructor() {
    inject(DestroyRef).onDestroy(() => this.pending?.unsubscribe());
  }

  protected valueOf(event: Event): string {
    return (event.target as HTMLInputElement).value;
  }

  protected recommendation(): Recommendation | undefined {
    const state = this.state();
    return state.status === 'found' ? state.recommendation : undefined;
  }

  protected search(event: Event): void {
    event.preventDefault();
    this.pending?.unsubscribe();
    // Aucun résultat précédent ne reste affiché pendant ou après une nouvelle recherche.
    this.state.set({ status: 'loading' });
    this.pending = this.recommendations
      .recommendHospital({
        specialty: this.specialty(),
        latitude: Number(this.latitude()),
        longitude: Number(this.longitude()),
      })
      .subscribe({
        next: (recommendation) => this.state.set({ status: 'found', recommendation }),
        error: () => this.state.set({ status: 'error' }),
      });
  }
}
