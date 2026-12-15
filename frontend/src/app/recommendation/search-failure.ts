import { HttpErrorResponse } from '@angular/common/http';
import { ProblemDetail, ProblemDetailReasonEnum } from '../api/generated';

/** Types des refus métier (422) du contrat OpenAPI, `urn:medhead:problem:<code>` (AD-12). */
export const PROBLEM_TYPES = {
  noHospitalAvailable: 'urn:medhead:problem:no-hospital-available',
  locationOutOfArea: 'urn:medhead:problem:location-out-of-area',
  unknownSpecialty: 'urn:medhead:problem:unknown-specialty',
} as const;

/**
 * Échec d'une recherche, tel que la page l'affiche :
 * - `refused` : refus métier lu dans les Problem Details, message et motif éventuel ;
 * - `session` : 401, la session est relancée par l'intercepteur de session, rien à afficher ici ;
 * - `unavailable` : toute autre erreur HTTP ou réseau, ou un refus illisible.
 */
export type SearchFailure =
  | { readonly kind: 'refused'; readonly message: string; readonly reason?: string }
  | { readonly kind: 'session' }
  | { readonly kind: 'unavailable' };

export const UNAVAILABLE_MESSAGE = 'Service indisponible, réessayer.';

const NO_HOSPITAL = 'Aucun hôpital disponible';

/** Message générique d'un `type` inconnu ; le `title` de l'API est affiché en dessous. */
const UNKNOWN_REFUSAL = 'Demande refusée';

const MESSAGES: Record<string, string> = {
  [PROBLEM_TYPES.noHospitalAvailable]: NO_HOSPITAL,
  [PROBLEM_TYPES.locationOutOfArea]: 'Position hors de la zone couverte',
  [PROBLEM_TYPES.unknownSpecialty]: 'Spécialité inconnue',
};

const REASONS: Record<string, string> = {
  [ProblemDetailReasonEnum.SpecialtyNotOffered]: 'aucun hôpital ne propose cette spécialité',
  [ProblemDetailReasonEnum.NoBedAvailable]: 'aucun lit disponible',
};

function text(value: unknown): string | undefined {
  return typeof value === 'string' && value.trim() !== '' ? value.trim() : undefined;
}

/**
 * Traduit l'échec de `POST /api/v1/recommendations` en message français. Seuls les refus 422 sont lus, par leur
 * `type` et leur `reason` ; un `type` ou un `reason` inconnu garde le `title` de l'API. Le `detail` n'est jamais
 * affiché, et aucune coordonnée n'entre dans un message.
 */
export function describeFailure(error: unknown): SearchFailure {
  if (!(error instanceof HttpErrorResponse)) {
    return { kind: 'unavailable' };
  }
  if (error.status === 401) {
    return { kind: 'session' };
  }
  const problem: Partial<Record<keyof ProblemDetail, unknown>> | null =
    error.status === 422 && typeof error.error === 'object' ? error.error : null;
  const type = text(problem?.type);
  const title = text(problem?.title);
  if (!problem || (!type && !title)) {
    return { kind: 'unavailable' };
  }
  const message = type !== undefined ? MESSAGES[type] : undefined;
  if (message === undefined) {
    return title
      ? { kind: 'refused', message: UNKNOWN_REFUSAL, reason: title }
      : { kind: 'unavailable' };
  }
  if (type !== PROBLEM_TYPES.noHospitalAvailable) {
    return { kind: 'refused', message };
  }
  const reasonCode = text(problem.reason);
  const reason = reasonCode !== undefined ? REASONS[reasonCode] : undefined;
  if (reason !== undefined) {
    return { kind: 'refused', message, reason };
  }
  // Motif inconnu ou absent : le titre de l'API est gardé s'il apporte quelque chose.
  return title && title !== message
    ? { kind: 'refused', message, reason: title }
    : { kind: 'refused', message };
}
