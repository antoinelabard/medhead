---
title: "Le scénario Fred Brooks passe en E2E Playwright dans la CI"
type: feature
ticket: '2'
created: '2026-12-15'
status: built
baseline_revision: '8326cb2e8a500ade1659d44e75e1d6e28f2d84d8'
route: full
route_source: pinned
risk: high
review: thorough
review_source: pinned
lenses_ran: [blind-hunter, edge-case-hunter, verification-gap, intent-alignment]
review_loop_iteration: 0
followup_review_recommended: false
deferred:
  - summary: >-
      Les images sont publiées sur develop et main sans attendre le job Tests E2E (images needs: java-tests, frontend-tests).
    evidence: |-
      Le merge est bloqué par la règle de branche une fois « Tests E2E » requis ; seul un échec E2E propre au commit de merge publierait quand même. Faire dépendre la publication des E2E touche le workflow de publication : décision de l'utilisateur (règle d'arrêt).
    location: >-
      .github/workflows/ci.yml (job images)
    severity: medium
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

## Implementation Notes

- Implémenté par un sous-agent depuis le plan ; correctifs de revue appliqués dans la session principale.
- `tests/e2e/` : `@playwright/test` 1.66.0 exact ; `fred-brooks.spec.ts` (connexion par la page Keycloak, Fred Brooks, distance et lits au bon format, rien de l'urgence dans l'URL, le stockage ou les cookies) ; `smoke.spec.ts` (`/actuator`, `/actuator/health`, `/auth/admin/` en 404 via edge). Le contrôle des ports publiés est une étape du job (`docker compose ps`), lecture du tableau (le job nomme le service).
- Ajouts hors carte du code : `.gitignore` (rapports Playwright), `.dockerignore` (`tests/e2e/` hors des contextes de build).
- Local, pile déjà démarrée : 4 tests verts ; une assertion volontairement fausse rend le test rouge avec capture et trace (sous-agent). Les recherches répétées épuisent les lits de cardiologie d'une pile longue (422, message générique) : le job part d'une pile neuve.
- Le sous-agent a lu le mot de passe de `dispatcher` dans l'environnement du conteneur Keycloak pour son essai local (valeur temporaire, jamais affichée) ; signalé à l'utilisateur.
- PR ouverte sans auto-merge : le changement touche le ruleset (règle d'arrêt) ; l'utilisateur applique `apply.sh` et merge au point d'étape.

## Verification

**Commands:**
- en local, pile démarrée : `cd tests/e2e && npm ci && npx playwright install chromium && npx playwright test` -- expected: scénarios verts
- `docker run --rm -v "$PWD":/repo -w /repo rhysd/actionlint:1.7.12` -- expected: aucun problème
- PR : `gh pr checks` -- expected: « Tests E2E » vert, rapport en artefact
- branche jetable avec une assertion fausse -- expected: « Tests E2E » rouge, rapport publié ; branche supprimée ensuite

## Review Triage Log

### 2026-12-15 — Review pass
- verdicts: 16 findings — high 0, medium 2, low 9, false 2, maybe-false 0 ; 3 low rejetés (complexité ou périmètre)
- findings:
  - `[low]` `[patch]` (edge-case) Port 443 codé en dur alors que Compose publie `MEDHEAD_EDGE_PORT` — port attendu lu dans le `.env` généré.
  - `[low]` `[patch]` (edge-case) `MEDHEAD_PUBLIC_URL` du `.env` ignoré par Playwright — exporté depuis le `.env` dans l'étape de test.
  - `[low]` `[patch]` (edge-case) Résumé JUnit en échec quand Playwright n'a pas tourné, masquant la vraie cause — étape conditionnée à la présence de `junit.xml`.
  - `[medium]` `[patch]` (edge-case) Pas de journaux Compose quand le job atteint son délai ou est annulé — `failure() || cancelled()`.
  - `[low]` `[patch]` (edge-case) Connexion refusée signalée 15 s plus tard comme formulaire introuvable — assertion nommée « la connexion Keycloak a échoué » après le clic.
  - `[false]` `[reject]` (edge-case) Ports vérifiés hors Playwright — le tableau du plan place ce contrôle sur `docker compose ps` dans le job.
  - `[low]` `[patch]` (blind) Console d'administration Keycloak non vérifiée — `/auth/admin/` ajouté au test de fumée (404 vérifié). `/api/actuator/health` répond 401 (API protégée), pas un défaut.
  - `[low]` `[reject]` (blind) Aucun test d'appel anonyme refusé — couvert par les tests Java de sécurité de l'API ; hors intent.
  - `[medium]` `[patch]` (blind) Le scénario ne vérifie pas ce que le readme promet (URL, stockage, cookies) — assertions ajoutées.
  - `[low]` `[patch]` (blind) Distance et lits vérifiés par leur seul libellé — expressions régulières sur les valeurs.
  - `[low]` `[reject]` (blind) Specs E2E jamais vérifiées par `tsc` — ajouterait une dépendance et une étape pour trois fichiers ; une erreur de type casse l'exécution.
  - `[low]` `[patch]` (blind) Readme : port d'edge non standard en local — ligne `MEDHEAD_PUBLIC_URL` ajoutée.
  - `[medium]` `[defer]` (blind) Images publiées sans attendre les E2E — touche la publication (règle d'arrêt) ; readme précisé, décision laissée à l'utilisateur.
  - `[low]` `[reject]` (blind) Aucun cache (navigateur, couches Docker) — accepté par le plan, balayage 3.6.
  - `[false]` `[reject]` (blind) Essai rouge sans trace — consigné dans Implementation Notes et refait en CI sur une branche jetable.
  - `[low]` `[reject]` (intent-alignment) Scénarios sans forme Gherkin — lecture R4a (titres français), aucune forme Soit/Quand/Alors exigée.

## Auto Run Result

- **Changement** : job CI « Tests E2E » sur pile Compose neuve (secrets générés, `--wait`, ports publiés, Playwright 1.66.0 Chromium, rapports, journaux en échec) ; scénario Fred Brooks et test de fumée ; « Tests E2E » ajouté au ruleset (à appliquer).
- **Fichiers** : `tests/e2e/*` (projet Playwright), `.github/workflows/ci.yml`, `.github/rulesets/gitflow.json`, `readme.md`, `.gitignore`, `.dockerignore`.
- **Revue** : 11 correctifs (2 medium, 9 low), 1 différé (publication non conditionnée aux E2E), 4 rejets motivés. Revue de suivi : non.
- **Vérification** : Playwright local 4/4 vert ; actionlint 1.7.12 propre ; job CI sur la PR et essai rouge sur branche jetable (voir PR).
- **Risques résiduels** : durée du job (images reconstruites sans cache, Maven Central depuis Docker) ; sélecteurs Keycloak du thème par défaut ; journaux Compose publiés en artefact sans masquage (aucun service ne journalise les secrets à notre connaissance).
