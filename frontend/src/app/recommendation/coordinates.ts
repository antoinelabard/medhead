/** Saisie des coordonnées de l'urgence : vérifiée avant tout appel à l'API (la zone couverte reste vérifiée par l'API). */

export type Axis = 'latitude' | 'longitude';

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
