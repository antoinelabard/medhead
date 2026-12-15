---
title: "Le scénario Fred Brooks passe en E2E Playwright dans la CI"
type: feature
ticket: '2'
created: '2026-12-15'
status: ready-for-dev
baseline_revision: ''
route: full
route_source: pinned
risk: high
review: thorough
review_source: pinned
lenses_ran: []
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/initiative-medhead-poc/tickets/epic-page-recherche/epic-page-recherche.md'
  - '{project-root}/_bmad-output/initiative-medhead-poc/tickets/epic-socle-plateforme/epic-socle-plateforme-retrospective.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Aucun test ne fait tourner la page, la connexion et l'API ensemble : le premier `Done when` de l'epic n'est pas prouvé en CI. Le parcours Compose n'est jamais exécuté par la CI (rétrospective du socle, F13 et F15, action 3).

**Approach:** Un projet Playwright dans `tests/e2e/`, version exacte épinglée après vérification de sa page de releases (1.66.0 au 2026-12-15), navigateur Chromium seul. Un job CI « Tests E2E » démarre la pile Compose neuve sur le runner, avec des secrets générés pour l'exécution, puis attend que tous les services soient sains. Il exécute ensuite le scénario Fred Brooks par la vraie page de connexion Keycloak et un test de fumée : seul `edge` publie un port, et `/actuator/health` répond 404 via `edge`. Le rapport est publié ; en cas d'échec, les journaux Compose aussi. Le check « Tests E2E » est ajouté à `gitflow.json` dans la même story ; l'utilisateur applique le ruleset au point d'étape (hitl).

## Boundaries & Constraints

**Always:**
- AD-17 : parcours de bout en bout par Playwright, rapports publiés en CI.
- La pile est démarrée par le même `compose.yaml` et le même profil `app` que le readme : aucune configuration propre à la CI dans `compose.yaml`.
- Les secrets de l'exécution sont générés par le job et ne sont jamais écrits dans le dépôt ni affichés.
- Aucun test ne suppose un nombre de lits précis : la pile est neuve à chaque exécution.
- Le certificat de développement auto-signé est accepté par Playwright seulement, pas par une option globale.
- Scénarios E2E en français, comme les scénarios Cucumber.

**Never:**
- appel direct à l'API ou à Keycloak pour obtenir le jeton dans le scénario : la connexion passe par la page ;
- relance automatique d'un test E2E rouge (`retries: 0`) ;
- port supplémentaire publié pour les besoins du test ;
- changement de `.github/rulesets/gitflow.json` hors de l'ajout du check « Tests E2E ».

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Fred Brooks | pile neuve, connexion `dispatcher`, cardiologie, `51.4990, -0.1190` | « Hôpital Fred Brooks » affiché | capture d'écran et trace jointes au rapport |
| Ports publiés | `docker compose ps` | seul `edge` publie un port (443) | le job échoue en nommant le service |
| Actuator via edge | `GET https://localhost/actuator/health` | 404 | — |
| Pile non saine | un service ne devient pas sain | le job échoue avant Playwright | journaux Compose publiés |
| Test cassé | assertion fausse (vérification ponctuelle, non commitée) | job rouge, rapport publié | — |

</frozen-after-approval>

## Code Map

- `tests/e2e/` (nouveau) :
  - `package.json` et `package-lock.json`, `@playwright/test` à version exacte ;
  - `playwright.config.ts` : `baseURL` `https://localhost`, `ignoreHTTPSErrors`, Chromium, `retries: 0`, rapports HTML et JUnit ;
  - `fred-brooks.spec.ts` et `smoke.spec.ts` ;
  - identifiants lus dans l'environnement.
- `.github/workflows/ci.yml` -- job `e2e-tests` (nom « Tests E2E »), à placer après les jobs de tests :
  - `.env` généré depuis `.env.example`, avec des secrets aléatoires ;
  - `docker compose --profile app up -d --build --wait` ;
  - installation de Chromium avec ses dépendances ;
  - exécution Playwright, rapport publié et résumé JUnit ;
  - journaux Compose publiés en cas d'échec ;
  - `docker compose down -v` ;
  - délai maximal du job fixé.
- `compose.yaml` -- lecture : profil `app`, `depends_on` et healthchecks ; l'image OSRM est tirée de GHCR (publique).
- `.github/rulesets/gitflow.json` -- ajout du check requis « Tests E2E ».
- `readme.md` -- lancer les E2E en local (pile démarrée, `npm ci` et `npx playwright test` dans `tests/e2e/`), section CI (nouveau job, nouveau check requis).

## Tasks & Acceptance

**Execution:**
- [ ] `tests/e2e/` : projet Playwright épinglé, configuration, scénario Fred Brooks par la page de connexion, test de fumée (ports publiés, `/actuator` en 404).
- [ ] Job « Tests E2E » dans `ci.yml`, secrets générés, pile neuve, rapports et journaux publiés, nettoyage.
- [ ] `gitflow.json` : check « Tests E2E » ajouté (application par l'utilisateur au point d'étape).
- [ ] Readme : E2E en local et en CI.

**Acceptance Criteria:**
- Given une PR, when la CI tourne, then le job « Tests E2E » démarre la pile, passe le scénario Fred Brooks et le test de fumée, et publie son rapport.
- Given une assertion volontairement fausse sur une branche jetable, when la CI tourne, then le job est rouge et son rapport montre l'échec (vérification faite une fois, branche supprimée).
- Given le ruleset appliqué par l'utilisateur, when on lit les règles de `develop`, then « Tests E2E » est requis.

## Spec Change Log

## Design Notes

Le job reconstruit les images avec Compose plutôt que de réutiliser celles du job `images` : c'est ce que fait un relecteur avec le readme, et cela évite de publier des images de PR. Le coût en temps est accepté ; le cache GHA des couches Docker peut être ajouté par le refactor sweep si le job devient lent.

Le test de fumée vit dans Playwright (requêtes HTTP) pour `/actuator`, et dans une étape shell (`docker compose ps --format`) pour les ports publiés.

## Verification

**Commands:**
- en local, pile démarrée : `cd tests/e2e && npm ci && npx playwright install chromium && npx playwright test` -- expected: scénarios verts
- `docker run --rm -v "$PWD":/repo -w /repo rhysd/actionlint:1.7.12` -- expected: aucun problème
- PR : `gh pr checks` -- expected: « Tests E2E » vert, rapport en artefact
- branche jetable avec une assertion fausse -- expected: « Tests E2E » rouge, rapport publié ; branche supprimée ensuite
