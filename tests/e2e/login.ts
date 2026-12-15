import { expect, Page } from '@playwright/test';

/** Utilisateur de démonstration du realm medhead ; son mot de passe vient de l'environnement, jamais du dépôt. */
export function dispatcher(): { username: string; password: string } {
  const password = process.env.MEDHEAD_KEYCLOAK_DISPATCHER_PASSWORD;
  if (!password) {
    throw new Error('MEDHEAD_KEYCLOAK_DISPATCHER_PASSWORD doit être défini (mot de passe de .env)');
  }
  return {
    username: process.env.MEDHEAD_E2E_USERNAME ?? 'dispatcher',
    password,
  };
}

/** URL de la page de connexion Keycloak, servie par edge sous /auth. */
export const KEYCLOAK_LOGIN = /\/auth\/realms\/medhead\/protocol\/openid-connect\/auth/;

/** Ouvre la page sans session : elle renvoie vers Keycloak, où `dispatcher` se connecte, puis revient. */
export async function logIn(page: Page): Promise<void> {
  const { username, password } = dispatcher();
  await page.goto('/');
  await expect(page).toHaveURL(KEYCLOAK_LOGIN);
  await page.locator('#username').fill(username);
  await page.locator('#password').fill(password);
  await page.locator('#kc-login').click();
  // Connexion refusée (mot de passe, verrouillage) : échec nommé ici plutôt qu'un formulaire introuvable.
  await expect(page, 'la connexion Keycloak a échoué').not.toHaveURL(/\/auth\//);
}
