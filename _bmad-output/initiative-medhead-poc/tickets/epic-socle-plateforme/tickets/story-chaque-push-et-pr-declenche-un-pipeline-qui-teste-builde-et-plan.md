---
title: 'Chaque push et PR déclenche un pipeline qui teste, builde et publie ses rapports'
type: chore
ticket: '2'
created: '2026-11-30'
status: in-progress
baseline_revision: 'ec89f825e94ee1770ede168e39c5675de618f5bd'
route: full
route_source: auto
risk: medium
review: ''
review_source: ''
lenses_ran: []
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/initiative-medhead-poc/tickets/epic-socle-plateforme/epic-socle-plateforme.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Rien ne vérifie automatiquement le dépôt : une régression des tests Java, des tests Angular ou du build d'une image n'est vue que si quelqu'un relance tout à la main, et les stories suivantes (publication GHCR, protections de branches) ont besoin d'un pipeline existant.

**Approach:** Un workflow GitHub Actions déclenché sur `push` et `pull_request` de toutes les branches, en trois jobs distincts — tests Java, tests Angular, images — dont les rapports JUnit sont publiés en artefacts et résumés dans l'exécution.

## Boundaries & Constraints

**Always:** jobs nommés et séparés : tests Java (`./mvnw -B verify`, JUnit Jupiter), tests Angular (`npm ci`, Vitest, `npm run build`), images (build de `frontend` et `recommendation-service` depuis leurs Dockerfile, contexte racine) ; le job images attend la réussite des deux jobs de tests ; rapports Surefire et Vitest en XML JUnit, téléversés en artefacts même quand les tests échouent, et résumés dans le résumé de l'exécution ; un test en échec rend le job rouge ; actions tierces épinglées par SHA de commit avec la version en commentaire ; Temurin 25 et Node lu depuis `frontend/.nvmrc` ; permissions du jeton minimales (`contents: read`) ; une exécution plus récente sur la même référence annule la précédente ; versions et commandes identiques à celles du readme.

**Never:** publication d'images ou connexion à GHCR (story 1.5) ; protections de branches (story 1.6) ; déploiement ; démarrage de Compose dans la CI ; secrets ; étiquette `latest` ; modification du code applicatif ou des tests existants hors configuration des rapports.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Push sur une branche | `git push` d'un commit sur n'importe quelle branche | exécution avec les jobs tests Java, tests Angular, images, tous verts | No error expected |
| Pull request | PR ouverte ou mise à jour vers n'importe quelle base | même pipeline sur le commit de fusion | No error expected |
| Test en échec | un test JUnit ou Vitest échoue | job de tests rouge, rapport quand même publié en artefact et résumé, job images non lancé | rapport publié par une étape `if: always()` |
| Image cassée | un Dockerfile ne builde plus | job images rouge, tests inchangés | échec du build signalé |
| Pushes rapprochés | deux pushes sur la même branche | l'exécution la plus ancienne est annulée | `concurrency` avec annulation |

</frozen-after-approval>

## Code Map

- `.github/workflows/` -- absent : tout est à créer.
- `pom.xml`, `mvnw`, `.mvn/wrapper/` -- build Java ; Surefire écrit `services/*/target/surefire-reports/TEST-*.xml` sans configuration ; les tests lisent `contracts/` et `specs/` via `maven.multiModuleProjectDirectory` (checkout complet requis).
- `frontend/package.json` -- `postinstall`/`pretest`/`prebuild` génèrent le client via `@openapitools/openapi-generator-cli` : **Java requis** dans le job Angular. `npm test` = `ng test` (builder `@angular/build:unit-test`, options `reporters` et `outputFile` pour JUnit).
- `frontend/.nvmrc` -- `24` ; `engines.node >= 22.22.3`.
- `frontend/Dockerfile`, `services/recommendation-service/Dockerfile` -- contexte racine, BuildKit (`--mount=type=cache`) ; `.dockerignore` racine.
- `compose.yaml` -- noms d'images `medhead/<service>:${MEDHEAD_IMAGE_TAG:-local}` ; ne pas le modifier.
- Versions vérifiées le 2026-11-30 : `actions/checkout` v7.0.1, `actions/setup-java` v6.3.0, `actions/setup-node` v7.1.0, `actions/upload-artifact` v7.0.2, `docker/setup-buildx-action` v4.4.1, `docker/build-push-action` v7.4.0, `mikepenz/action-junit-report` v6.7.1 (résumé de job, `annotate_only` sans permission `checks: write`).

## Tasks & Acceptance

**Execution:**
- [ ] `.github/workflows/ci.yml` -- workflow `CI` : déclencheurs `push` (toutes branches) et `pull_request`, `concurrency` par référence avec annulation, `permissions: contents: read` ; job `java-tests` (setup-java Temurin 25 avec cache Maven, `./mvnw -B verify`, artefact `java-test-reports`, résumé JUnit) ; job `frontend-tests` (setup-java pour le générateur, setup-node depuis `.nvmrc` avec cache npm, `npm ci`, tests avec reporter JUnit vers `frontend/test-results/junit.xml`, `npm run build`, artefact `frontend-test-reports`, résumé JUnit) ; job `images` (`needs` des deux, matrice `frontend` / `recommendation-service`, Buildx, build sans push étiqueté `medhead/<service>:sha-<court>`, cache `type=gha`) -- pipeline.
- [ ] `frontend/angular.json` ou `frontend/package.json` -- script ou options du builder `test` produisant `test-results/junit.xml` en plus de la sortie console, sans changer le comportement de `npm test` en local -- rapport Vitest.
- [ ] `frontend/.gitignore`, `.dockerignore` -- ignorer `test-results/` -- pas de rapport versionné ni copié dans l'image.
- [ ] `readme.md` -- une ligne « Intégration continue » : déclencheurs, jobs, où trouver les rapports (le readme complet est la story 1.7).

**Acceptance Criteria:**
- Given la PR de cette story, when elle est ouverte, then l'onglet Actions montre les jobs tests Java, tests Angular et images, tous verts.
- Given une exécution terminée, when on l'ouvre, then le résumé affiche le décompte des tests Java et Angular, et les artefacts `java-test-reports` et `frontend-test-reports` sont téléchargeables.
- Given un test volontairement cassé sur une branche jetable, when on la pousse, then le job concerné est rouge, son rapport est publié et le job images ne s'exécute pas.

## Implementation Notes

## Plan Change Log

## Review Triage Log

## Design Notes

Le job Angular installe Java parce que `npm ci` génère le client OpenAPI (`postinstall`) ; ne pas contourner par `--ignore-scripts`, le pipeline doit prouver la chaîne contrat → client comme en local.

Le job images n'utilise pas Compose : `docker/build-push-action` avec `push: false` et une matrice par service, structure que la story 1.5 étendra avec la connexion GHCR et `push: true`.

## Verification

**Commands:**
- `docker run --rm -v "$PWD":/repo -w /repo rhysd/actionlint:1.7.12 -color` -- expected: aucun problème signalé
- `cd frontend && npm test -- --watch=false` -- expected: tests verts, `test-results/junit.xml` produit
- `./mvnw -B verify && ls services/recommendation-service/target/surefire-reports/TEST-*.xml` -- expected: BUILD SUCCESS, rapports présents
- `gh run list --branch feature/story-1-2-pipeline --limit 3` puis `gh run view <id>` -- expected: exécution `CI` réussie avec les trois jobs et les deux artefacts

**Manual checks (if no CLI):**
- Onglet Actions de la PR : résumé des tests Java et Angular visible, artefacts présents.
- Branche jetable avec un test cassé : job rouge, rapport publié, images sautées ; supprimer la branche ensuite.
