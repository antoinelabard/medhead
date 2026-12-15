import { Component, computed, DestroyRef, inject, signal } from '@angular/core';
import { Subscription } from 'rxjs';
import { Recommendation, RecommendationsService } from '../api/generated';
import { SpecialtyList } from '../specialties/specialty-list';
import { BrowserPosition, PositionFailure } from './browser-position';
import { describeFailure, UNAVAILABLE_MESSAGE } from './search-failure';

type State =
  | { readonly status: 'idle' }
  | { readonly status: 'loading' }
  | { readonly status: 'found'; readonly recommendation: Recommendation }
  | { readonly status: 'refused'; readonly message: string; readonly reason?: string }
  | { readonly status: 'unavailable' };

const KILOMETERS = new Intl.NumberFormat('fr-FR', {
  minimumFractionDigits: 1,
  maximumFractionDigits: 1,
});

type Axis = 'latitude' | 'longitude';

const LIMITS: Record<Axis, number> = { latitude: 90, longitude: 180 };

/** Nombre décimal, point ou virgule comme séparateur, signe facultatif. */
const DECIMAL = /^[+-]?(\d+([.,]\d*)?|[.,]\d+)$/;

/** Coordonnée saisie : sa valeur, ou la raison de son refus (affichée sous le champ). */
export function parseCoordinate(
  raw: string,
  axis: Axis,
): { readonly value: number } | { readonly error: string } {
  const text = raw.trim();
  if (text === '') {
    return { error: `${axis} requise` };
  }
  if (!DECIMAL.test(text)) {
    return { error: 'nombre décimal attendu' };
  }
  const value = Number(text.replace(',', '.'));
  const limit = LIMITS[axis];
  if (value < -limit || value > limit) {
    return { error: `${axis} entre -${limit} et ${limit}` };
  }
  return { value };
}

const POSITION_FAILURES: Record<PositionFailure, string> = {
  denied: 'Géolocalisation refusée, saisissez les coordonnées.',
  unavailable: 'Position indisponible, saisissez les coordonnées.',
  timeout: 'Position non obtenue dans les 10 secondes, saisissez les coordonnées.',
  unsupported: 'Géolocalisation non prise en charge par ce navigateur, saisissez les coordonnées.',
};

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
      @if (specialtyMissing()) {
        <p class="field-error">spécialité requise</p>
      }
      <p>
        <label for="latitude">Latitude</label>
        <input
          id="latitude"
          name="latitude"
          type="text"
          inputmode="decimal"
          autocomplete="off"
          [value]="latitude()"
          [attr.aria-invalid]="latitudeShown() ? 'true' : null"
          [attr.aria-describedby]="latitudeShown() ? 'latitude-error' : null"
          (input)="latitude.set(valueOf($event))"
          (blur)="touched.update((t) => ({ ...t, latitude: true }))"
        />
        @if (latitudeShown(); as message) {
          <span id="latitude-error" class="field-error">{{ message }}</span>
        }
      </p>
      <p>
        <label for="longitude">Longitude</label>
        <input
          id="longitude"
          name="longitude"
          type="text"
          inputmode="decimal"
          autocomplete="off"
          [value]="longitude()"
          [attr.aria-invalid]="longitudeShown() ? 'true' : null"
          [attr.aria-describedby]="longitudeShown() ? 'longitude-error' : null"
          (input)="longitude.set(valueOf($event))"
          (blur)="touched.update((t) => ({ ...t, longitude: true }))"
        />
        @if (longitudeShown(); as message) {
          <span id="longitude-error" class="field-error">{{ message }}</span>
        }
      </p>
      <p>
        <button
          type="button"
          [disabled]="!position.available || locating()"
          [attr.aria-describedby]="position.available ? null : 'position-message'"
          (click)="locate()"
        >
          Ma position
        </button>
        <!-- Région toujours présente : seul son texte change, pour que le message soit annoncé. -->
        <span id="position-message" role="status">{{ positionMessage() ?? '' }}</span>
      </p>
      <button type="submit" [disabled]="!valid() || state().status === 'loading'">
        Rechercher
      </button>
    </form>

    @switch (state().status) {
      @case ('loading') {
        <p role="status">Recherche en cours…</p>
      }
      @case ('refused') {
        @if (refusal(); as refusal) {
          <div role="alert" class="refusal">
            <p>{{ refusal.message }}</p>
            @if (refusal.reason) {
              <p>Motif : {{ refusal.reason }}</p>
            }
          </div>
        }
      }
      @case ('unavailable') {
        <p role="alert">{{ unavailableMessage }}</p>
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
  protected readonly unavailableMessage = UNAVAILABLE_MESSAGE;
  protected readonly touched = signal<Record<Axis, boolean>>({ latitude: false, longitude: false });
  protected readonly locating = signal(false);
  protected readonly position = inject(BrowserPosition);
  protected readonly positionMessage = signal<string | null>(
    this.position.available ? null : POSITION_FAILURES.unsupported,
  );

  private readonly parsed = computed(() => ({
    latitude: parseCoordinate(this.latitude(), 'latitude'),
    longitude: parseCoordinate(this.longitude(), 'longitude'),
  }));
  /** Message d'un champ, montré dès qu'il a été saisi ou quitté. */
  protected readonly latitudeShown = computed(() => this.shown('latitude'));
  protected readonly longitudeShown = computed(() => this.shown('longitude'));
  /** Coordonnées valides mais aucune spécialité : le bouton inactif dit pourquoi. */
  protected readonly specialtyMissing = computed(
    () =>
      this.specialty() === '' &&
      'value' in this.parsed().latitude &&
      'value' in this.parsed().longitude,
  );
  protected readonly valid = computed(
    () =>
      this.specialty() !== '' &&
      'value' in this.parsed().latitude &&
      'value' in this.parsed().longitude,
  );

  private readonly recommendations = inject(RecommendationsService);
  private pending?: Subscription;

  constructor() {
    inject(DestroyRef).onDestroy(() => this.pending?.unsubscribe());
  }

  private shown(axis: Axis): string | null {
    const parsed = this.parsed()[axis];
    const visible = this.touched()[axis] || this[axis]() !== '';
    return visible && 'error' in parsed ? parsed.error : null;
  }

  /** Remplit les champs avec la position du navigateur, arrondie à 4 décimales ; ne lance pas la recherche. */
  protected async locate(): Promise<void> {
    this.locating.set(true);
    this.positionMessage.set(null);
    try {
      const { latitude, longitude } = await this.position.locate();
      this.latitude.set(latitude.toFixed(4));
      this.longitude.set(longitude.toFixed(4));
    } catch (failure) {
      this.positionMessage.set(
        POSITION_FAILURES[failure as PositionFailure] ?? POSITION_FAILURES.unavailable,
      );
    } finally {
      this.locating.set(false);
    }
  }

  protected valueOf(event: Event): string {
    return (event.target as HTMLInputElement).value;
  }

  protected recommendation(): Recommendation | undefined {
    const state = this.state();
    return state.status === 'found' ? state.recommendation : undefined;
  }

  protected refusal(): { readonly message: string; readonly reason?: string } | undefined {
    const state = this.state();
    return state.status === 'refused' ? state : undefined;
  }

  protected search(event: Event): void {
    event.preventDefault();
    const { latitude, longitude } = this.parsed();
    // Jamais d'appel avec une saisie invalide, même si l'envoi contourne le bouton (touche Entrée).
    if (!this.valid() || !('value' in latitude) || !('value' in longitude)) {
      this.touched.set({ latitude: true, longitude: true });
      return;
    }
    this.pending?.unsubscribe();
    // Aucun résultat précédent ne reste affiché pendant ou après une nouvelle recherche.
    this.state.set({ status: 'loading' });
    this.pending = this.recommendations
      .recommendHospital({
        specialty: this.specialty(),
        latitude: latitude.value,
        longitude: longitude.value,
      })
      .subscribe({
        next: (recommendation) => this.state.set({ status: 'found', recommendation }),
        error: (error: unknown) => this.fail(error),
      });
  }

  /** Seul le dernier échec est affiché ; un 401 n'affiche rien, l'intercepteur de session relance la connexion. */
  private fail(error: unknown): void {
    const failure = describeFailure(error);
    switch (failure.kind) {
      case 'refused':
        this.state.set({ status: 'refused', message: failure.message, reason: failure.reason });
        return;
      case 'session':
        this.state.set({ status: 'idle' });
        return;
      case 'unavailable':
        this.state.set({ status: 'unavailable' });
    }
  }
}
