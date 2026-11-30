---
title: 'Le readme explique build, exécution, tests, pipeline et Gitflow'
type: chore
ticket: '7'
created: '2026-11-30'
status: built
baseline_revision: '1cb50ed1d7f878724a73a5e80ba668e2838a7823'
route: full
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

**Problem:** Le readme est une suite de paragraphes ajoutés story après story : il ne dit ni comment proposer un changement (branches, commits, PR, release), ni où trouver quoi, et un nouveau développeur ou un relecteur ne peut pas s'en servir seul.

**Approach:** Réécrire `readme.md` en document de référence structuré : prérequis, démarrage de la PoC, organisation du dépôt, tests, pipeline et GHCR, règles Gitflow réutilisables (branches et nommage, commits, PR, protections, release et hotfix avec montée de version), dépannage, et une section par epic que les epics suivants complètent.

## Boundaries & Constraints

**Always:** en français ; chaque commande citée exécutée telle quelle pendant la vérification ; noms de jobs, checks, services, variables et chemins identiques au dépôt ; Gitflow : `main` (releases), `develop` (intégration), branches préfixées `feature/`, `fix/`, `docs/`, `chore/` issues de `develop`, `release/x.y.z` et `hotfix/x.y.z` ; commits au format Conventional Commits ; montée de version par `versions-maven-plugin` 2.25.3 (racine et `<parent>` des modules) ; sections d'epic dans l'ordre de l'arbre des tickets (socle, recommandation, page de recherche, tenue en charge, documentation et reporting), la section socle décrivant ce qui est livré et les autres marquées « à compléter ».

**Never:** contenu des epics non livrés présenté comme existant ; secret, adresse e-mail ou donnée personnelle ; reporting d'architecture (dépôt séparé, epic documentation) ; modification d'un autre fichier que `readme.md`.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Démarrage par le readme seul | clone neuf, Docker seul, commandes du readme | PoC démarrée, liste des spécialités sur `https://localhost` | No error expected |
| Tests par le readme seul | clone neuf avec JDK 25 et Node 24 | tests Java et Angular verts | No error expected |
| Port 443 indisponible | `MEDHEAD_EDGE_PORT=8443` dans `.env` comme décrit | PoC sur `https://localhost:8443` | section dépannage |
| Mauvais JDK | `java` en version 21 dans le `PATH` | le readme explique l'erreur `requireJavaVersion` et la correction | section dépannage |
| Proposer un changement | développeur suivant la section Gitflow | branche bien nommée depuis `develop`, PR vers `develop`, checks requis connus | No error expected |

</frozen-after-approval>

## Code Map

- `readme.md` -- seul fichier modifié ; reprendre tout le contenu actuel (démarrage, certificat, port, Kafka, CI, GHCR, ruleset) sans perte.
- `compose.yaml`, `.env.example` -- services `edge-cert`, `edge`, `frontend`, `recommendation-service`, `hospital-registry`, `kafka`, `kafka-init` ; `MEDHEAD_EDGE_PORT`, `MEDHEAD_IMAGE_TAG`.
- `.github/workflows/ci.yml`, `.github/rulesets/{gitflow.json,apply.sh}` -- jobs, 6 checks requis, publication GHCR et règle d'étiquette de version.
- `frontend/package.json` -- scripts `start`, `test`, `test:ci`, `build`, `generate:api` ; `frontend/proxy.conf.json` (dev vers `localhost:8080`).
- Montée de version vérifiée : `./mvnw -B org.codehaus.mojo:versions-maven-plugin:2.25.3:set -DnewVersion=<v> -DprocessAllModules=true -DgenerateBackupPoms=false` modifie `pom.xml` et les deux `<parent>`.
- Branches et commits existants : `feature/<…>`, `docs/<…>` ; messages `feat:`, `ci:`, `chore:`, `docs:`.

## Tasks & Acceptance

**Execution:**
- [x] `readme.md` -- réécriture complète selon l'Intent, avec sommaire -- document de référence.

**Acceptance Criteria:**
- Given un clone neuf, when on suit uniquement le readme, then la PoC démarre, les tests passent et la marche à suivre pour proposer un changement est claire.

## Implementation Notes

- Sections : prérequis, démarrage (table des 7 services Compose), organisation du dépôt, développer et tester (dont développement sans Docker), CI et images, Gitflow (branches, commits, PR, protections, release/hotfix), dépannage, une section par epic. Tout le contenu de l'ancien readme est repris.
- Commandes vérifiées le 2026-11-30 : `versions-maven-plugin:2.25.3:set` dans un worktree jetable (met à jour les 3 POM) ; `./mvnw -pl services/recommendation-service spring-boot:run` (80 spécialités sur `localhost:8080`, readiness UP sur 8081).
- Vérification sur un clone neuf de `develop` avec le nouveau readme, volumes vides : `docker compose --profile app up -d --build --wait` → 5 services healthy, `edge-cert` et `kafka-init` « Exited (0) », 80 spécialités via `https://localhost`, page servie ; `./mvnw -B verify` BUILD SUCCESS ; `nvm use`, `npm ci`, `npm run test:ci` (5 tests, `test-results/junit.xml`), `npm run build` OK.
- Contrôle des 94 noms entre accents graves : jobs, checks requis, services, scripts npm, variables et chemins existent ; les seuls non trouvés sont des chemins d'URL, des commandes, des exemples de branches, `.env` (non versionné) et des noms courts de fichiers existants.

## Plan Change Log

## Review Triage Log

| # | Lens | Location | Finding | Verdict | Route | Evidence |
|---|------|----------|---------|---------|-------|----------|
| 1 | quick | `frontend/angular.json` (arbre de travail) | Modification hors périmètre | false | rejected | Hors du diff revu et exclue du commit. |
| 2 | quick | readme, hotfix | Le report de `main` dans `develop` y amène la version finale du hotfix ; `develop` cesse de publier son étiquette de version | medium | patch | Consigne ajoutée : garder la version `-SNAPSHOT` de `develop` dans les trois POM lors du report. |
| 3 | quick | readme, organisation du dépôt | `specs/` et l'arbre des tickets absents | low | patch | Lignes `specs/`, `_bmad-output/`, `_bmad/`, `.claude/`, `.agents/` ajoutées (dossiers vérifiés). |
| 4 | quick | readme, développer sans Docker | Deux commandes au premier plan dans un même bloc | low | patch | Deux terminaux, deux blocs. |
| 5 | quick | readme, dépannage JDK | Secours Docker non fonctionnel (pas d'`unzip` dans l'image JDK : échec SHA-256 du wrapper, reproduit ; fichiers créés en root) ; règle `requireJavaVersion` non nommée | medium | patch | Secours retiré au profit de l'installation d'un JDK 25 ; règle et plugin nommés. |
| 6 | quick | readme, dépannage Node | Symptôme faux (`npm ci` ne fait qu'avertir) et contradiction avec les prérequis | low | patch | Ligne réécrite (`ng test`/`ng build`, Node ≥ 22.22.3, 24 recommandé) ; prérequis alignés. |

## Verification

**Commands:**
- clone neuf dans un répertoire temporaire, puis exactement les commandes du readme : `docker compose --profile app up -d --build --wait`, `curl -sk https://localhost/api/v1/specialties | jq length` -- expected: services healthy, 80
- dans le même clone : `./mvnw -B verify` et `cd frontend && npm ci && npm run test:ci && npm run build` -- expected: verts
- `grep -oE '`[^`]+`' readme.md` relu contre le dépôt -- expected: chaque nom de job, check, service, variable et chemin existe
