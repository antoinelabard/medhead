import { expect, test } from '@playwright/test';
import { KEYCLOAK_LOGIN, logIn } from './login';

test.describe('Session', () => {
  test("l'en-tête nomme la personne connectée ; « Se déconnecter » ferme la session et la page redemande la connexion", async ({
    page,
  }) => {
    await logIn(page);

    const header = page.getByRole('banner');
    // Utilisateur de démonstration du realm : prénom et nom (infra/keycloak/medhead-realm.json).
    await expect(header).toContainText('Intervenant Démonstration');
    await page.getByLabel('Latitude').fill('51.4990');

    await header.getByRole('button', { name: 'Se déconnecter' }).click();

    // Keycloak ferme la session et ramène sur la page, qui renvoie vers la connexion : la session SSO est bien close.
    await expect(page).toHaveURL(KEYCLOAK_LOGIN);
    await expect(page.locator('#username')).toBeVisible();
    const stored = await page.evaluate(() => JSON.stringify({ ...sessionStorage }));
    expect(stored).not.toContain('authzData');

    // Une nouvelle connexion repart d'une page vide.
    await logIn(page);
    await expect(page.getByLabel('Latitude')).toHaveValue('');
  });
});
