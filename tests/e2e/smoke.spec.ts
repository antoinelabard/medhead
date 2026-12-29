import { expect, test } from '@playwright/test';

/**
 * Test de fumée de la pile Compose (rétrospective du socle, action 3) : ni Actuator ni la console d'administration
 * Keycloak ne sont routés par edge.
 * Les ports publiés sont vérifiés par le job CI (`docker compose ps`), hors du navigateur.
 */
test.describe('Fumée de la pile', () => {
  for (const path of ['/actuator', '/actuator/health', '/actuator/prometheus', '/auth/admin/']) {
    test(`${path} répond 404 via edge`, async ({ request }) => {
      const response = await request.get(path, { maxRedirects: 0 });
      expect(response.status()).toBe(404);
    });
  }
});
