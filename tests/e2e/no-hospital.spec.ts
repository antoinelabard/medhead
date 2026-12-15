import { expect, test } from '@playwright/test';
import { logIn } from './login';

test.describe('Aucun hôpital ne convient', () => {
  test('la chirurgie vasculaire, offerte par aucun hôpital, affiche le motif du refus', async ({
    page,
  }) => {
    await logIn(page);

    const specialty = page.getByLabel('Spécialité');
    await expect(specialty).toBeVisible();
    await specialty.selectOption('vascular-surgery');
    await page.getByLabel('Latitude').fill('51.4990');
    await page.getByLabel('Longitude').fill('-0.1190');
    await page.getByRole('button', { name: 'Rechercher' }).click();

    // Le refus vient de l'API (422 no-hospital-available, motif specialty-not-offered), traduit par la page.
    const alert = page.getByRole('alert');
    await expect(alert).toContainText('Aucun hôpital disponible');
    await expect(alert).toContainText('Motif : aucun hôpital ne propose cette spécialité');
    await expect(alert).not.toContainText('51.49');
    await expect(page.getByRole('region', { name: 'Hôpital recommandé' })).toHaveCount(0);
  });
});
