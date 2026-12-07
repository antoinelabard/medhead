---
title: 'POST /api/v1/recommendations renvoie Fred Brooks depuis la copie locale'
type: feature
ticket: '9'
created: '2026-12-07'
status: built
baseline_revision: 'df11e3bd97f65722385c26fdf3e024092d23916c'
route: full
route_source: auto
risk: high
review: quick
review_source: pinned
lenses_ran: [quick]
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/initiative-medhead-plateforme/architecture-medhead-plateforme/architecture-medhead-plateforme.md'
  - '{project-root}/_bmad-output/initiative-medhead-poc/tickets/epic-recommandation-hopital/tickets/story-post-api-v1-recommendations-renvoie-fred-brooks-a-partir-des-plan.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Les états d'hôpitaux publiés par le registre (story 1) ne sont consommés par personne et aucune recommandation n'est servie.

**Approach:** `recommendation-service` reconstruit en mémoire une copie locale depuis les deux topics d'état et sert `POST /api/v1/recommendations` : hôpital le plus proche à vol d'oiseau offrant la spécialité avec un lit disponible, marqué `degraded: true` (repli d'AD-8 tant qu'OSRM n'existe pas). Scénario Cucumber Fred Brooks en français.

## Boundaries & Constraints

**Always:** AD-2, AD-4, AD-7, AD-12, AD-15, AD-17 de l'architecture. Propres à cette story :
- consommation par `assign` de toutes les partitions, sans `group.id` ni offset validé, depuis le début à chaque démarrage ; readiness DOWN tant que chaque partition n'a pas atteint l'offset de fin relevé au démarrage ;
- version ≤ version connue ignorée, par hôpital et par topic ; tombstone = état retiré, version connue conservée ;
- candidat seulement avec profil et capacité reçus ;
- `no-hospital-available` en 422, Problem Details `type` = `urn:medhead:problem:no-hospital-available` (décision 2026-12-07) ;
- ni coordonnées ni spécialité dans les journaux, y compris en cas d'erreur de validation.

**Never:** OSRM, égalités, `unknown-specialty`, `location-out-of-area`, motif détaillé de l'absence (stories 2, 3) ; authentification (story 4) ; `recommendationId` et réservation (story 5) ; métriques `medhead_local_view_*` (epic-tenue-en-charge) ; écriture de la copie hors des événements reçus.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Fred Brooks | `{specialty: cardiology, latitude, longitude}` près de Fred Brooks, jeu `scenario` reçu | 200 `{hospital: {hospitalId, name: Hôpital Fred Brooks, latitude, longitude, availableBeds: 2}, distanceMeters, degraded: true}` | — |
| Sans lit | cardiologie près de Julia Crusher (0 lit) | Fred Brooks | — |
| Aucun candidat | spécialité qu'aucun hôpital n'offre | 422 `application/problem+json`, `no-hospital-available` | — |
| Corps invalide | latitude hors [-90, 90], champ manquant, code mal formé | 400 Problem Details | aucune coordonnée journalisée |
| Version en retard | version ≤ version connue | copie inchangée | ignoré |
| Tombstone | valeur nulle sur un topic d'état | hôpital plus candidat | — |
| Profil sans capacité | seul le profil reçu | pas candidat | — |
| Message illisible | JSON invalide ou `ce_type` différent du topic | ignoré, consommation continue | avertissement sans contenu |

</frozen-after-approval>

## Code Map

- `contracts/openapi/medhead-api.yaml` -- ajouter le tag `recommendations`, `POST /api/v1/recommendations` (`recommendHospital`), `RecommendationRequest`, `Recommendation`, `RecommendedHospital` ; réponses 200, 400, 422, `default` en `ProblemDetail` existant.
- `contracts/events/*.schema.json`, `contracts/fixtures/scenario.json`, `infra/kafka/topics.yaml` -- livrés en story 1 ; ne pas modifier.
- `services/recommendation-service/pom.xml` -- génération OpenAPI déjà configurée ; ajouter Kafka, Testcontainers Kafka, Cucumber (BOM déjà dans le POM racine), `jackson-dataformat-yaml` en test, propriété Surefire `medhead.infra.dir`.
- `services/recommendation-service/.../ApplicationConfiguration.java` -- assemble les cas d'usage sans Spring.
- `services/recommendation-service/.../adapters/in/web/SpecialtiesController.java` -- modèle d'adaptateur sur interface générée.
- `services/recommendation-service/src/test/.../SpecialtiesApiContractTest.java` -- modèle de validation contre l'OpenAPI.
- `services/hospital-registry/src/test/.../support/` -- `IntegrationTest` (Kafka sans auto-création), `KafkaTopics`, `Contracts` : à reproduire dans `recommendation-service` (mise en commun au refactor sweep).
- `services/hospital-registry/.../domain/HospitalId.java` -- dérivation `UUID.nameUUIDFromBytes("medhead:hospital:" + code)`, à reproduire dans les tests qui publient le scénario.
- `compose.yaml` -- `recommendation-service` : bootstrap Kafka, dépend de `hospital-registry` sain.
- `readme.md` -- section « Recommandation d'hôpital ».

## Tasks & Acceptance

**Execution:**
- [ ] `contracts/openapi/medhead-api.yaml` -- contrat de la recommandation.
- [ ] `services/recommendation-service/pom.xml` -- dépendances et propriétés de test.
- [ ] `domain/` -- `GeoPoint` (distance haversine en mètres), `HospitalProfile`, `HospitalCapacity`, `LocalHospitalView` (versions par hôpital et par topic, tombstones, candidats), `HospitalRecommender` (spécialité, lit > 0, plus proche).
- [ ] `application/` -- `RecommendHospital` (résultat ou vide) et `UpdateLocalView`, appelé par l'adaptateur Kafka.
- [ ] `adapters/in/kafka/` -- consommateur sur un fil dédié (assign, `seekToBeginning`, offsets de fin relevés au démarrage, réessai si Kafka absent), lecture des payloads et de `ce_type` ; indicateur `localView` dans le groupe readiness.
- [ ] `adapters/in/web/RecommendationsController` -- interface générée ; vide → `ErrorResponseException` 422.
- [ ] `application.yml` -- bootstrap `MEDHEAD_RECOMMENDATION_SERVICE_KAFKA_BOOTSTRAP_SERVERS`, groupe readiness `readinessState,localView`.
- [ ] Tests -- unitaires du domaine couvrant la matrice ; contrat 200, 400 et 422 contre l'OpenAPI ; aucune coordonnée dans la sortie capturée ; intégration Kafka Testcontainers (topics depuis `topics.yaml`, messages validés contre les JSON Schema avant publication) : version en retard, tombstone, message illisible, readiness ; Cucumber `features/recommandation.feature` (`# language: fr`) : scénario Fred Brooks ; `ManagementEndpointsTest` avec Kafka.
- [ ] `compose.yaml`, `readme.md` -- configuration et exemple `curl -sk -X POST https://localhost/api/v1/recommendations`.

**Acceptance Criteria:**
- Given la PoC démarrée avec un `.env` rempli, when on poste cardiologie près de Fred Brooks sur `https://localhost/api/v1/recommendations`, then 200 avec Hôpital Fred Brooks et `degraded: true`.
- Given la CI, when « Tests Java » tourne, then le scénario Cucumber apparaît dans les rapports et passe.
- Given `cd frontend && npm ci && npm run test:ci`, when le client est régénéré depuis le contrat modifié, then les tests Angular restent verts.

## Implementation Notes

- Implémenté directement dans la session (sans sous-agent de code).
- Domaine : `GeoPoint` (haversine, rayon moyen 6 371 008,8 m), `HospitalProfile`, `HospitalCapacity`, `CandidateHospital`, `LocalHospitalView` (`ConcurrentHashMap`, `compute` atomique, version conservée après tombstone), `HospitalRecommender`, `Recommendation`.
- Application : `RecommendHospital`, `UpdateLocalView` (seule voie d'écriture de la copie).
- Adaptateur Kafka : `HospitalStateConsumer` (`SmartLifecycle`, fil dédié, `KafkaConsumer` sans `group.id` construit depuis `KafkaProperties`, réessai toutes les 2 s), `CatchUpTracker`, `StateRecordHandler` (contrôle `ce_type`, clé = `hospitalId`, champs requis ; avertissement sans contenu), indicateur `localView` (OUT_OF_SERVICE puis UP) dans le groupe readiness.
- Web : `RecommendationsController` ; 422 par `ErrorResponseException` avec `ProblemDetail`.
- Cucumber : suite `RecommandationFeatureTest`, contexte `CucumberSpringConfiguration`, `junit-platform.properties` (pas de seconde découverte) ; scénario « sans lit » ajouté, ligne « Sans lit » de la matrice.
- Utilitaires de test reproduits du registre (`KafkaTopics`, `Contracts`) et `StateEventPublisher` (payloads validés contre les JSON Schema avant envoi).
- Frontend : client régénéré (`RecommendationsService`), tests et build verts avec Node 24 (`.nvmrc`) ; Node 22.22.2 local refusé par Angular CLI.
- Incident de vérification : le volume PostgreSQL créé avec le mot de passe temporaire de la story 1 rejetait celui du `.env` de l'utilisateur ; volume recréé, ligne ajoutée au dépannage du readme.
- Vérifié : `./mvnw -B verify` vert ; Compose complet ; via edge : Fred Brooks 200 `degraded: true`, près de Julia Crusher → Fred Brooks, spécialité absente → 422, latitude 95 → 400 ; aucune coordonnée dans les journaux.

## Plan Change Log

## Review Triage Log

**Passe 1 (lens quick)** — high 0, medium 3, low 4, false 0, maybe-false 0. Aucun intent_gap ni bad_plan.

| # | Constat | Verdict | Route | Preuve / action |
|---|---------|---------|-------|-----------------|
| 1 | Le test Kafka de version en retard passerait même si v4 était appliquée (4 → 0 → 1) | medium | patch | Vérifié. Le test rejoue v4 après v6, puis attend un hôpital marqueur et vérifie que la capacité reste 1 pendant 1 s. |
| 2 | Readiness « pas prête avant rattrapage » non testée contre Kafka | medium | patch | Vérifié. Nouveau test : états publiés avant le démarrage d'un second consommateur ; dès qu'il se dit prêt, sa copie les contient tous. |
| 3 | Hôpitaux de `HospitalStateConsumerTest` en cardiologie à Londres, visibles des scénarios Cucumber (marge d'environ 400 m) | medium | patch | Vérifié. Hôpitaux déplacés à (-20, 20), en `tropical-medicine`. |
| 4 | Message sans `ce_type` accepté, contraire à AD-4 | low | patch | Vérifié. `ce_type` désormais obligatoire et égal au topic ; tests ajustés, cas sans en-tête ajouté. |
| 5 | Le test des journaux ne vérifie ni la spécialité ni une spécialité mal formée | low | patch | Assertions et requêtes ajoutées ; aucune spécialité journalisée. |
| 6 | Commentaire Compose promettant une copie déjà remplie | low | patch | Vérifié : la santé du registre n'atteste pas la publication. Commentaire corrigé. |
| 7 | L'étape Cucumber « les hôpitaux du jeu » n'attend pas les versions qu'elle vient de publier | low | defer | Réel mais sans effet tant que les données du scénario ne changent pas ; devient nécessaire quand un scénario consomme un lit (story 5). Inscrit dans deferred-work.md. |

Vérification après patchs : `./mvnw -B verify` vert (88 tests) ; PoC reconstruite, Fred Brooks 200 via edge.

## Design Notes

- Classement sans départage : la story 3 ajoute lits puis nom ; d'ici là, à distance égale, l'ordre n'est pas garanti.
- Démarrage avant toute publication du registre : offsets de fin à 0, donc prêt avec une copie vide ; Compose atténue en attendant `hospital-registry` sain.
- Le scénario Cucumber publie lui-même les états du jeu `scenario` sur Kafka (comme le registre), avec des versions croissantes d'une exécution à l'autre : la recommandation est testée sans le registre.

## Verification

**Commands:**
- `./mvnw -B verify` -- expected: BUILD SUCCESS, Cucumber, Testcontainers et ArchUnit verts.
- `cd frontend && npm ci --no-audit --no-fund && npm run test:ci` -- expected: vert.
- `docker compose --profile app up -d --build --wait` puis `curl -sk -X POST https://localhost/api/v1/recommendations -H 'Content-Type: application/json' -d '{"specialty":"cardiology","latitude":51.499,"longitude":-0.119}'` -- expected: 200, Hôpital Fred Brooks, `degraded: true`.
