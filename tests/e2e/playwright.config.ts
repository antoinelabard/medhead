import { defineConfig, devices } from '@playwright/test';

/**
 * Parcours de bout en bout (AD-17) contre la pile Compose démarrée comme dans le readme : tout passe par `edge`,
 * à l'URL publique de la PoC (`MEDHEAD_PUBLIC_URL`, https://localhost par défaut).
 */
export default defineConfig({
  testDir: '.',
  testMatch: '*.spec.ts',
  fullyParallel: false,
  workers: 1,
  forbidOnly: !!process.env.CI,
  // Un test rouge n'est jamais relancé : un échec intermittent est un défaut à comprendre.
  retries: 0,
  timeout: 60_000,
  expect: { timeout: 15_000 },
  outputDir: 'test-results',
  reporter: [
    ['list'],
    ['html', { open: 'never', outputFolder: 'playwright-report' }],
    ['junit', { outputFile: 'results/junit.xml' }],
  ],
  use: {
    baseURL: process.env.MEDHEAD_PUBLIC_URL ?? 'https://localhost',
    // Certificat de développement auto-signé d'edge : accepté par Playwright seul, jamais par une option globale.
    ignoreHTTPSErrors: true,
    locale: 'fr-FR',
    screenshot: 'only-on-failure',
    trace: 'retain-on-failure',
  },
  projects: [{ name: 'chromium', use: { ...devices['Desktop Chrome'] } }],
});
