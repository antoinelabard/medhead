---
title: 'hospital-registry démarre en squelette hexagonal avec ses sondes'
type: feature
ticket: '3'
created: '2026-11-30'
status: built
baseline_revision: '5dcd4b5ad209c225f8fad5e9e19bd9f9d01d12db'
route: full
route_source: auto
risk: low
review: quick
review_source: pinned
lenses_ran: [quick]
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/initiative-medhead-plateforme/architecture-medhead-plateforme/architecture-medhead-plateforme.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Seul `recommendation-service` existe ; `hospital-registry`, futur seul écrivain des données hospitalières (AD-1), n'a ni module, ni image, ni place dans Compose et le pipeline, alors que l'epic recommandation va s'y brancher.

**Approach:** Ajouter le module Maven `services/hospital-registry` sur le modèle de `recommendation-service` : application Spring Boot vide de métier mais structurée en `domain` / `application` / `adapters/in` / `adapters/out`, Actuator (santé, sondes, métriques) sur 8081, journaux ECS, image non root, service Compose healthy sur le réseau `backend`, job d'image dans le pipeline et check correspondant ajouté au ruleset.

## Boundaries & Constraints

**Always:** paquet racine `com.medhead.registry` ; couches documentées par `package-info.java` ; un test ArchUnit vérifie AD-2 (domaine sans framework, adaptateurs dépendant de l'application, aucun adaptateur dépendant d'un autre) dans `hospital-registry` et aussi dans `recommendation-service` ; Actuator sur `MEDHEAD_HOSPITAL_REGISTRY_MANAGEMENT_PORT` (8081 par défaut) exposant `health` et `metrics`, sondes liveness/readiness ; journaux ECS `service.name=hospital-registry` ; variables `MEDHEAD_HOSPITAL_REGISTRY_<CLÉ>` ; image multi-stage `eclipse-temurin:25.0.5.1_2-{jdk,jre}-noble`, utilisateur 10001, healthcheck readiness sans outil externe ; service Compose en profil `app`, réseau `backend` seul, aucun port publié, non routé par `edge` ; versions exactes épinglées (ArchUnit 1.5.1 en propriété du POM parent) ; job `Image hospital-registry` dans la matrice du workflow `CI` ; check `Image hospital-registry` ajouté à `.github/rulesets/gitflow.json`, réappliqué par l'utilisateur (hitl).

**Never:** PostgreSQL, Flyway, Kafka, endpoint REST métier ou contrat OpenAPI pour ce service (epic recommandation) ; Prometheus (`/actuator/prometheus`, epic tenue en charge) ; route `edge` vers `hospital-registry` ; modification du comportement de `recommendation-service` hors exposition de `metrics` et test ArchUnit.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Démarrage | `docker compose --profile app up -d --build --wait` | `hospital-registry` healthy à côté des autres services | No error expected |
| Sondes | `GET :8081/actuator/health/liveness` et `/readiness` dans le conteneur | 200, `{"status":"UP"}` | No error expected |
| Métriques | `GET :8081/actuator/metrics` dans le conteneur | 200, liste de métriques (`jvm.memory.used`…) | No error expected |
| Isolation | depuis l'hôte, et via `https://localhost/…` | aucun port publié ; aucune route `edge` | non joignable |
| Journaux | `docker compose logs hospital-registry` | lignes JSON ECS avec `service.name` = `hospital-registry` | No error expected |
| Violation d'architecture | une classe de `domain` importe Spring | test ArchUnit rouge | build en échec |

</frozen-after-approval>

## Code Map

- `services/recommendation-service/` -- modèle à reproduire : `pom.xml` (sans openapi-generator ni ressource de référentiel), `RecommendationServiceApplication.java`, `src/main/resources/application.yml` (management 8081, probes, ECS), `Dockerfile` (unzip à l'étape build, healthcheck bash `/dev/tcp`). Ne pas modifier hors `management.endpoints.web.exposure.include` (+ `metrics`) et nouveau test ArchUnit.
- `pom.xml` (racine) -- `<modules>` à compléter ; propriétés d'outillage épinglées ; `maven-enforcer-plugin` `requirePluginVersions`.
- `compose.yaml` -- services `recommendation-service` (modèle de healthcheck), réseau `backend` interne ; `edge` ne dépend pas de `hospital-registry`.
- `.github/workflows/ci.yml` -- matrice `images` (`service`, `dockerfile`) ; `java-tests` couvre déjà tous les modules via `./mvnw -B verify`.
- `.github/rulesets/gitflow.json`, `.github/rulesets/apply.sh` -- checks requis ; réappliquer par le script.
- `readme.md` -- sections « Démarrer la PoC » et « Intégration continue ».

## Tasks & Acceptance

**Execution:**
- [x] `pom.xml` -- module `services/hospital-registry`, propriété `archunit.version` 1.5.1 et gestion de `archunit-junit5` -- build.
- [x] `services/hospital-registry/pom.xml`, `HospitalRegistryApplication.java`, `package-info.java` des quatre couches, `application.yml` -- squelette hexagonal, Actuator `health,metrics` sur 8081, ECS -- service.
- [x] `services/hospital-registry/src/test/…` -- test de démarrage (contexte, liveness/readiness/metrics UP sur le port de gestion aléatoire) et test ArchUnit AD-2 -- preuve.
- [x] `services/recommendation-service/src/main/resources/application.yml`, `src/test/…/ArchitectureTest.java` -- exposer `metrics`, test ArchUnit AD-2 -- cohérence R6.
- [x] `services/hospital-registry/Dockerfile` -- multi-stage non root, healthcheck readiness -- image.
- [x] `compose.yaml` -- service `hospital-registry` (profil `app`, `backend`, healthcheck, image `medhead/hospital-registry:${MEDHEAD_IMAGE_TAG:-local}`) -- démarrage.
- [x] `.github/workflows/ci.yml`, `.github/rulesets/gitflow.json` -- entrée de matrice et check requis `Image hospital-registry` -- pipeline.
- [x] `readme.md` -- mentionner `hospital-registry` (démarrage, CI, checks requis) -- documentation.

**Acceptance Criteria:**
- Given la PR de cette story, when le pipeline tourne, then le job `Image hospital-registry` est vert à côté des autres.
- Given le ruleset réappliqué, when on lit les règles de `develop`, then `Image hospital-registry` fait partie des checks requis.

## Implementation Notes

- Surprise : avec deux modules déclarés dans le POM parent, un Dockerfile qui ne copie que son propre module échoue (`ProjectBuildingException`), y compris celui de `recommendation-service`. Les deux Dockerfile Java extraient les `pom.xml` de tous les modules dans une étape `poms` (couche `dependency:go-offline` en cache tant qu'aucun POM ne change, y compris avec le cache GHA de la CI), puis copient tout `services/`. Ajouter un service ne demande pas de modifier les autres Dockerfile. Vérifié : après une modification de source seule, `go-offline` reste `CACHED` et seul `package` est refait.
- ArchUnit (après revue) : trois règles par service — domaine ne dépendant que de `java..` et de lui-même (liste blanche), application sans adaptateur, tranches `adapters.(*).(*)` indépendantes entre elles (couvre in↔out et out↔out). `allowEmptyShould(true)` seulement dans `hospital-registry` (couches encore vides). Preuves : une classe du domaine important Spring, puis une important Micrometer, et un adaptateur sortant dépendant d'un autre font échouer les règles ; classes retirées.
- `recommendation-service` : `ManagementEndpointsTest` vérifie `metrics` et readiness sur le port de gestion et l'absence d'Actuator sur le port applicatif.
- `ManagementEndpointsTest` : `@SpringBootTest(RANDOM_PORT)` avec `management.server.port=0`, `@LocalManagementPort` (`org.springframework.boot.test.web.server`) ; vérifie liveness, readiness, `metrics` (`jvm.memory.used`) et l'absence d'Actuator sur le port applicatif.
- Vérifié le 2026-11-30 : `./mvnw -B verify` vert (tests ArchUnit et de gestion dans les deux services) ; Compose de zéro : 4 conteneurs healthy, `hospital-registry` sans port publié, sondes et métriques 200 sur 8081, uid 10001, journaux ECS `service.name=hospital-registry`, `https://localhost/actuator/metrics` 404, API des spécialités inchangée (80) ; `actionlint` sans erreur.
- Le ruleset mis à jour doit être réappliqué par l'utilisateur (`.github/rulesets/apply.sh`).

## Plan Change Log

## Review Triage Log

| # | Lens | Location | Finding | Verdict | Route | Evidence |
|---|------|----------|---------|---------|-------|----------|
| 1 | quick | `ArchitectureTest` (2 services) | Adaptateurs du même côté non vérifiés entre eux | medium | patch | Règle `slices().matching("…adapters.(*).(*)..").should().notDependOnEachOther()` ; violation out↔out détectée. |
| 2 | quick | `ArchitectureTest` (2 services) | Liste noire de frameworks incomplète (Micrometer, networknt…) | medium | patch | Liste blanche `java..` + `..domain..` ; import Micrometer détecté. |
| 3 | quick | `recommendation-service` `ArchitectureTest` | `allowEmptyShould(true)` sur des couches non vides | low | patch | Flag retiré de ce service. |
| 4 | quick | Dockerfile Java | Plus de couche de dépendances en cache dans la CI (cache GHA sans montages) | medium | patch | Étape `poms` + `go-offline` en cache ; vérifié `CACHED` après modification de source. |
| 5 | quick | `recommendation-service` `application.yml` | Exposition de `metrics` non testée | low | patch | `ManagementEndpointsTest` ajouté (2 tests). |
| 6 | quick | `hospital-registry/pom.xml` | `spring-boot-starter-webmvc-test` inutilisé | low | patch | Dépendance supprimée. |
| 7 | quick | critère 2 | Ruleset pas encore réappliqué | false | rejected | Étape hitl en attente de l'utilisateur, pas un défaut du diff. |
| 8 | quick | `frontend/angular.json` | Modification hors périmètre dans l'arbre | false | rejected | Hors du diff revu et exclue du commit. |

## Verification

**Commands:**
- `./mvnw -B verify` -- expected: BUILD SUCCESS, tests de démarrage et ArchUnit verts dans les deux services
- `docker compose --profile app up -d --build --wait && docker compose ps` -- expected: `hospital-registry` healthy, aucun port publié
- `docker compose exec hospital-registry bash -c 'exec 3<>/dev/tcp/127.0.0.1/8081; printf "GET /actuator/metrics HTTP/1.0\r\n\r\n" >&3; cat <&3'` -- expected: 200 avec `jvm.memory.used`
- `docker compose logs hospital-registry --no-log-prefix | tail -1 | jq -r '.service.name'` -- expected: `hospital-registry`
- `docker run --rm -v "$PWD":/repo -w /repo rhysd/actionlint:1.7.12` -- expected: aucun problème
- `gh pr checks <PR>` -- expected: 5 checks verts dont `Image hospital-registry`

**Manual checks (if no CLI):**
- Ajouter temporairement un import Spring dans une classe de `domain` : le test ArchUnit échoue ; retirer l'import.
