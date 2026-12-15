import { expect, test } from '@playwright/test';

/** Utilisateur de démonstration du realm medhead ; son mot de passe vient de l'environnement, jamais du dépôt. */
function dispatcher(): { username: string; password: string } {
  const password = process.env.MEDHEAD_KEYCLOAK_DISPATCHER_PASSWORD;
  if (!password) {
    throw new Error('MEDHEAD_KEYCLOAK_DISPATCHER_PASSWORD doit être défini (mot de passe de .env)');
  }
  return { username: process.env.MEDHEAD_E2E_USERNAME ?? 'dispatcher', password };
}

test.describe('Recommandation depuis la page', () => {
  test("une urgence cardiologique près de Fred Brooks est envoyée à l'Hôpital Fred Brooks", async ({
    page,
  }) => {
    const { username, password } = dispatcher();

    // Sans session, la page renvoie vers la connexion Keycloak, servie par edge sous /auth.
    await page.goto('/');
    await expect(page).toHaveURL(/\/auth\/realms\/medhead\/protocol\/openid-connect\/auth/);
    await page.locator('#username').fill(username);
    await page.locator('#password').fill(password);
    await page.locator('#kc-login').click();
    // Connexion refusée (mot de passe, verrouillage) : échec nommé ici plutôt qu'un formulaire introuvable.
    await expect(page, 'la connexion Keycloak a échoué').not.toHaveURL(/\/auth\//);

    // Retour sur la page, connecté : le formulaire de recherche s'affiche.
    const specialty = page.getByLabel('Spécialité');
    await expect(specialty).toBeVisible();
    await specialty.selectOption('cardiology');
    await page.getByLabel('Latitude').fill('51.4990');
    await page.getByLabel('Longitude').fill('-0.1190');
    await page.getByRole('button', { name: 'Rechercher' }).click();

    // La pile est neuve à chaque exécution, mais aucun nombre de lits n'est supposé.
    const result = page.getByRole('region', { name: 'Hôpital recommandé' });
    await expect(result.getByRole('heading')).toHaveText('Hôpital Fred Brooks');
    await expect(result).toContainText(/Distance : \d+,\d km/);
    await expect(result).toContainText(/Lits disponibles : \d+/);

    // Rien de l'urgence ne reste dans le navigateur : ni dans l'URL, ni dans le stockage, ni dans un cookie.
    expect(page.url()).not.toContain('51.49');
    const stored = await page.evaluate(() =>
      JSON.stringify({ local: { ...localStorage }, session: { ...sessionStorage } }),
    );
    expect(stored).not.toContain('51.49');
    expect(stored).not.toContain('Fred Brooks');
    const cookies = JSON.stringify(await page.context().cookies());
    expect(cookies).not.toContain('51.49');
    expect(cookies).not.toContain('Fred Brooks');
  });
});
