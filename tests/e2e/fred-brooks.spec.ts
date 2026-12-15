import { expect, test } from '@playwright/test';
import { logIn } from './login';

test.describe('Recommandation depuis la page', () => {
  test("une urgence cardiologique près de Fred Brooks est envoyée à l'Hôpital Fred Brooks", async ({
    page,
  }) => {
    // Sans session, la page renvoie vers la connexion Keycloak, servie par edge sous /auth.
    await logIn(page);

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
