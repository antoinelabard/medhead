import { Injectable } from '@angular/core';

/** Raison d'un échec de géolocalisation, telle que la page l'explique. */
export type PositionFailure = 'denied' | 'unavailable' | 'timeout' | 'unsupported';

export interface Coordinates {
  readonly latitude: number;
  readonly longitude: number;
}

/** Délai accordé au navigateur pour fournir la position. */
export const POSITION_TIMEOUT_MS = 10_000;

/**
 * Position du navigateur, demandée seulement à l'appel (jamais au chargement) ; rien n'est conservé ici.
 * Enveloppe `navigator.geolocation` pour que les tests la remplacent.
 */
@Injectable({ providedIn: 'root' })
export class BrowserPosition {
  get available(): boolean {
    return typeof navigator !== 'undefined' && !!navigator.geolocation;
  }

  locate(): Promise<Coordinates> {
    if (!this.available) {
      return Promise.reject<Coordinates>('unsupported' satisfies PositionFailure);
    }
    return new Promise((resolve, reject) =>
      navigator.geolocation.getCurrentPosition(
        ({ coords }) => resolve({ latitude: coords.latitude, longitude: coords.longitude }),
        (error) => reject(failureOf(error)),
        { enableHighAccuracy: false, timeout: POSITION_TIMEOUT_MS, maximumAge: 0 },
      ),
    );
  }
}

function failureOf(error: GeolocationPositionError): PositionFailure {
  switch (error.code) {
    case error.PERMISSION_DENIED:
      return 'denied';
    case error.TIMEOUT:
      return 'timeout';
    default:
      return 'unavailable';
  }
}
