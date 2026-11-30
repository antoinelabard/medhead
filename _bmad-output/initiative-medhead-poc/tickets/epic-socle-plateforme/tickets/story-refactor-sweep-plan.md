---
title: 'Refactor sweep'
type: refactor
ticket: '8'
created: '2026-11-30'
status: built
baseline_revision: '73fba43094097dec69c30223c29311c347aace84'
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

**Problem:** Les stories 1.1 à 1.7 ont laissé des éléments différés ou écartés en revue, dont un a déjà fait échouer le pipeline (erreur 429 de Maven Central sur la PR #10) ; l'epic ne peut se clore sans les traiter ou les reporter explicitement.

**Approach:** Nettoyage seul, sans comportement nouveau :
1. Épingler `# syntax=docker/dockerfile:1.29.0` dans les quatre Dockerfile (élément différé, story 1.4).
2. Mettre en cache dans le job `Tests Angular` le jar du générateur OpenAPI, stocké hors de `node_modules` (que `npm ci` efface) grâce à `storageDir` dans `frontend/openapitools.json`, clé tirée de ce fichier (écarté en story 1.2, puis cause de l'échec 429).
3. Factoriser dans `compose.yaml` le healthcheck de readiness identique des deux services Java par une ancre YAML (`x-java-readiness`).
4. Marquer comme traité l'élément différé « checks requis » (réglé par la story 1.6 : `Tests Java` et `Tests Angular` requis directement).
5. **Decision (2026-11-30) :** commiter la modification d'Angular CLI dans `frontend/angular.json` (`"analytics": false`), et fermer l'issue GitHub #2 de la story 1.1 (restée ouverte, `Closes` ne se déclenchant qu'au merge sur `main`) ; les branches distantes fusionnées sont conservées.

Reportés explicitement, consignés dans ce plan : Dockerfile Java quasi identiques (une factorisation par argument de build est un refactor d'image à part entière) ; valeurs de configuration Kafka contenant une virgule et `packages: write` sur les exécutions sans publication (écartés en revue, sans changement de contexte) ; lignes de vérification obsolètes dans les plans des stories terminées (historique, non modifié).

</frozen-after-approval>

## Implementation Notes

Voie oneshot : une ligne par Dockerfile, une étape de cache dans `ci.yml`, une ancre dans `compose.yaml`.

- Éléments différés au démarrage (`deferred-work.md`) : « checks requis » (story 1.2) — traité par la story 1.6, aucun changement ; « `# syntax=docker/dockerfile:1` mouvant » (story 1.4) — traité, `1.29.0` dans les 4 Dockerfile, résolu par BuildKit (`docker/dockerfile:1.29.0@sha256:572c…`).
- Surprise : `npm ci` efface `node_modules`, où le générateur rangeait son jar ; `storageDir: ~/.openapi-generator` dans `frontend/openapitools.json` (le `~` est développé par la CLI) le place hors de `node_modules`, puis `actions/cache` v6.1.0 (épinglé par SHA) le conserve avec la clé `openapi-generator-<hash de openapitools.json>`. Vérifié en local : « Downloaded 7.27.0 to custom storage location ~/.openapi-generator ». L'image `frontend` n'est pas concernée (client généré par l'image openapi-generator).
- `compose.yaml` : ancre `x-java-readiness` ; healthchecks résolus identiques pour les deux services (`docker compose config`).
- `frontend/angular.json` : `"analytics": false` commité (décision). Issue #2 fermée avec renvoi à la PR #3 (décision) ; branches distantes conservées.
- Vérifié le 2026-11-30 : `actionlint` sans erreur ; `npm ci` + `npm run test:ci` (5 tests) ; Compose : tous les services healthy, 80 spécialités via `edge` ; `./mvnw -B verify` vert.

## Verification

**Commands:**
- `docker run --rm -v "$PWD":/repo -w /repo rhysd/actionlint:1.7.12` -- expected: aucun problème
- `docker compose --profile app config -q && docker compose --profile app up -d --build --wait` -- expected: configuration valide, tous les services healthy (healthchecks factorisés identiques)
- `./mvnw -B verify` -- expected: BUILD SUCCESS
- PR de la story : `gh pr checks` -- expected: 6 checks verts ; à la seconde exécution, le cache du jar est restauré (`Cache restored`) et `npm ci` ne télécharge pas le jar

## Review Triage Log

- medium — `deferred-work.md` : les deux éléments résolus restaient listés comme en attente (critère 4 non rempli). patch : section « Traités » ajoutée en fin de fichier, avec la résolution de chaque entrée, sans modifier les entrées d'origine (règle du workflow).
