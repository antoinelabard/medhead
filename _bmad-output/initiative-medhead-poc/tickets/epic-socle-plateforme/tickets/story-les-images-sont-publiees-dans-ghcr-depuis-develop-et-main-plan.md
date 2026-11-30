---
title: 'Les images sont publiées dans GHCR depuis develop et main'
type: chore
ticket: '5'
created: '2026-11-30'
status: built
baseline_revision: '958f635cc50b7e6cc3a1e401728ad0953a1c1715'
route: oneshot
route_source: auto
risk: low
review: quick
review_source: pinned
lenses_ran: [quick]
review_loop_iteration: 0
context: []
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Le pipeline construit les images mais ne les publie nulle part : aucune image identique et réutilisable n'existe pour les environnements suivants (AD-14), et le socle de production devra partir des mêmes images.

**Approach:** Dans le job `images` du workflow `CI`, uniquement sur un `push` vers `develop` ou `main` : connexion à GHCR avec `GITHUB_TOKEN` (permission `packages: write` limitée à ce job) et publication de chaque image sous `ghcr.io/<owner>/medhead-<service>`, étiquetée avec la version du POM racine (seule source de version du dépôt) et `sha-<court>`, jamais `latest`, avec le label OCI `org.opencontainers.image.source` qui rattache le paquet au dépôt. Sur les autres branches et en PR, le job continue de seulement construire.

**Decision (2026-11-30, revue) :** `sha-<court>` est toujours publié ; l'étiquette de version n'est posée par `develop` que si la version finit par `-SNAPSHOT`, et par `main` que si elle ne finit pas par `-SNAPSHOT`. Une version finale ne vient donc que de `main`, et `develop` ne peut pas écraser l'image d'une release pendant la fenêtre où il porte encore sa version.

</frozen-after-approval>

## Implementation Notes

Voie oneshot : une trentaine de lignes dans `.github/workflows/ci.yml` et un paragraphe du readme.

- `PUBLISH` (env du job) vrai seulement pour un `push` sur `refs/heads/develop` ou `refs/heads/main` ; connexion `docker/login-action` v4.8.0 (épinglée par SHA) conditionnée dessus ; `push: ${{ env.PUBLISH == 'true' }}`.
- Version lue dans `pom.xml` racine par `python3` (ElementTree, présent sur le runner) : `0.1.0-SNAPSHOT` aujourd'hui, donc étiquette mutable sur `develop` tant que la version n'est pas relevée ; `sha-<court>` reste immuable. Propriétaire mis en minuscules (`${GITHUB_REPOSITORY_OWNER,,}`), exigence de GHCR.
- Labels OCI `org.opencontainers.image.source` (rattache le paquet au dépôt) et `org.opencontainers.image.revision`.
- `permissions: packages: write` au niveau du job `images` seulement ; les jobs de tests restent en `contents: read`.
- Après revue : règle d'étiquette de version selon la branche (décision utilisateur), simulée localement sur les 4 cas (develop/main × SNAPSHOT/finale) ; `concurrency` n'annule plus les push sur `develop` et `main` (les publications passent à la suite) ; label `revision` aligné sur le commit de l'étiquette `sha-`.

## Verification

**Commands:**
- `docker run --rm -v "$PWD":/repo -w /repo rhysd/actionlint:1.7.12` -- expected: aucun problème
- PR de la story : `gh pr checks` -- expected: 6 checks verts, aucune publication (journal du job : pas de connexion ni de push)
- après le merge sur `develop` : `gh run view` de l'exécution `push` -- expected: 4 images poussées avec les étiquettes `<version>` et `sha-<court>`
- `gh api /user/packages?package_type=container` (ou page Packages du dépôt) -- expected: `medhead-frontend`, `medhead-recommendation-service`, `medhead-hospital-registry`, `medhead-kafka-init`, chacun avec les deux étiquettes et sans `latest`

## Review Triage Log

- medium — `ci.yml` étiquettes : `develop` peut écraser l'étiquette de version publiée par `main` (fenêtre Gitflow après une release). HALT, décision utilisateur : version `-SNAPSHOT` seulement depuis `develop`, version finale seulement depuis `main` ; implémenté et simulé.
- medium — `ci.yml` `concurrency` : deux merges rapprochés annulaient la première publication, parfois en cours de matrice. patch : `cancel-in-progress` faux pour les push sur `develop` et `main`.
- low — `ci.yml` label `revision` : `github.sha` (commit de fusion) au lieu du commit de tête en PR. patch : valeur de l'étape `Étiquettes`.
- low — `ci.yml` `permissions: packages: write` accordé aussi aux exécutions sans publication. rejeté : jeton non exposé au build (`.dockerignore` exclut `.git/`, connexion conditionnelle), isolation = job séparé, complexité non justifiée.
- false — `frontend/angular.json` modifié dans l'arbre : hors du diff revu et exclu du commit.
