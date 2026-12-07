---
title: 'Les distances routières départagent les candidats via OSRM'
type: feature
ticket: '2'
created: '2026-12-07'
status: built
baseline_revision: 'fe6f71c1fd8f617216a592c7501efb8dcb04b90e'
route: full
route_source: auto
risk: high
review: quick
review_source: pinned
lenses_ran: [quick]
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/initiative-medhead-plateforme/architecture-medhead-plateforme/architecture-medhead-plateforme.md'
  - '{project-root}/_bmad-output/initiative-medhead-poc/tickets/epic-recommandation-hopital/tickets/story-post-api-v1-recommendations-renvoie-fred-brooks-depuis-la-co-plan.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** La recommandation classe à vol d'oiseau (`degraded: true`) ; la mission exige la distance réellement à parcourir.

**Approach:** Une image de données OSRM du Grand Londres, construite par un workflow GitHub, sert `routing-service`. `recommendation-service` garde les *k* candidats les plus proches à vol d'oiseau, puis les départage par la distance routière de l'appel OSRM `table` ; si OSRM échoue, le repli à vol d'oiseau reste. Un jeu de part et d'autre de la Tamise le démontre en Cucumber.

## Boundaries & Constraints

**Always:** AD-2, AD-8, AD-14, AD-15, AD-17. Propres à cette story :
- extrait épinglé : Geofabrik `greater-london-260101.osm.pbf`, sha256 `c5b032b45475ca68a0b993c3927c688142c671f3f271d074b233eafeac2e20fe` ; image de base `ghcr.io/project-osrm/osrm-backend:v26.11.0-debian` ; image publiée `ghcr.io/<owner>/medhead-osrm-data:2026-01-01`, jamais `latest` ;
- port `TravelDistancePort` ; *k* = `MEDHEAD_RECOMMENDATION_SERVICE_ROUTING_CANDIDATES` (5) ; délai `MEDHEAD_RECOMMENDATION_SERVICE_ROUTING_TIMEOUT` (80 ms) ;
- distance nulle (injoignable) : candidat exclu ; OSRM en échec ou toutes nulles : classement à vol d'oiseau, distance × `MEDHEAD_RECOMMENDATION_SERVICE_ROUTING_DETOUR_FACTOR` (1,3), `degraded: true` ;
- `contracts/fixtures/bbox.json` = emprise de l'extrait ; tout jeu factice s'y trouve ;
- ni coordonnées ni URL OSRM dans les journaux ;
- package GHCR `medhead-osrm-data` public, rendu public par l'utilisateur après la première publication (décision 2026-12-07) ;
- workflow `osrm-data` déclenché à la main et par tout push modifiant `infra/osrm/**`, sur toutes les branches (décision 2026-12-07).

**Never:** disjoncteur et tests avec OSRM coupé (story 7) ; égalités, `location-out-of-area` (story 3) ; OSRM joignable depuis l'hôte ; API de routage tierce.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Route contre vol d'oiseau | neurochirurgie à Thamesmead (51.5040, 0.1160), jeu `road-vs-crow` | Hôpital de Plumstead (≈ 6,8 km par la route), pas Beckton (plus proche à vol d'oiseau, ≈ 10 km par la route) ; `degraded: false` | — |
| Fred Brooks | jeu `scenario` | Fred Brooks, `degraded: false` | — |
| Au-delà de *k* | plus de *k* candidats | seuls les *k* plus proches à vol d'oiseau sont envoyés à OSRM | — |
| Candidat injoignable | distance `null` pour un candidat | candidat exclu, les autres classés par la route | — |
| Toutes injoignables | toutes `null` | vol d'oiseau × coefficient, `degraded: true` | — |
| OSRM en échec | erreur, code ≠ `Ok` ou délai dépassé | vol d'oiseau × coefficient, `degraded: true` | avertissement sans coordonnées |

</frozen-after-approval>

## Code Map

- `services/recommendation-service/.../domain/HospitalRecommender.java` -- classement actuel à vol d'oiseau, toujours `degraded: true` : à scinder en présélection des *k* plus proches et décision sur distances routières ou repli.
- `services/recommendation-service/.../application/RecommendHospital.java` -- orchestre copie locale, présélection, port, décision.
- `services/recommendation-service/.../ApplicationConfiguration.java` -- assemblage sans Spring.
- `services/recommendation-service/src/test/.../bdd/` et `features/recommandation.feature` -- étapes réutilisables ; `support/IntegrationTest` (Kafka statique) à compléter d'OSRM.
- `services/recommendation-service/src/test/.../support/StateEventPublisher.publishFixture` -- publie tout jeu de `contracts/fixtures/`.
- `services/hospital-registry/pom.xml` (ressource `fixtures`, `include` `scenario.json`), `.../adapters/in/fixtures/ScenarioFixtureTest.java` (bornes du Grand Londres codées en dur → `bbox.json`).
- `compose.yaml`, `.env.example` -- `MEDHEAD_HOSPITAL_REGISTRY_FIXTURES` par défaut.
- `.github/workflows/ci.yml` -- modèle d'actions épinglées par SHA, `docker/login-action`, `docker/build-push-action`.

## Tasks & Acceptance

**Execution:**
- [ ] `infra/osrm/Dockerfile` -- étape de préparation : `ADD --checksum=sha256:…` de l'extrait, `osrm-extract -p /opt/car.lua`, `osrm-partition`, `osrm-customize` ; image finale : base épinglée, `curl` pour la sonde, fichiers `.osrm*`, utilisateur non root, `osrm-routed --algorithm mld` sur 5000.
- [ ] `.github/workflows/osrm-data.yml` -- construit et publie l'image dans GHCR (`packages: write`), étiquette tirée du Dockerfile (`workflow_dispatch` et push sur `infra/osrm/**`).
- [ ] `contracts/fixtures/bbox.json`, `contracts/fixtures/road-vs-crow.json` -- emprise de l'extrait ; Beckton (51.5160, 0.0700) et Plumstead (51.4890, 0.0590), 3 lits, `neurosurgery`.
- [ ] `domain/` -- présélection des *k* plus proches ; décision par distances routières (exclusion des nulles) ou repli avec coefficient.
- [ ] `application/port/TravelDistancePort` -- distances routières d'un point vers des destinations, une valeur absente par destination injoignable ; échec signalé par exception.
- [ ] `adapters/out/routing/OsrmTravelDistance` -- `RestClient`, `GET /table/v1/driving/{coords}?sources=0&annotations=distance`, délai de connexion et de lecture, réponse `code` ≠ `Ok` = échec ; propriétés `MEDHEAD_RECOMMENDATION_SERVICE_ROUTING_URL`, `_TIMEOUT`, `_CANDIDATES`, `_DETOUR_FACTOR`.
- [ ] Tests -- domaine (matrice) ; adaptateur contre un faux serveur HTTP (réponse `Ok`, `null`, code d'erreur, délai) ; Testcontainers OSRM ; Cucumber « route contre vol d'oiseau » ; scénario Fred Brooks attendu `degraded: false` ; jeux factices dans `bbox.json` (les deux services).
- [ ] `compose.yaml` -- `routing-service` sur `backend` (sonde HTTP), `recommendation-service` en dépend ; registre chargeant `scenario.json` et `road-vs-crow.json` ; jeu embarqué dans le jar du registre.
- [ ] `readme.md` -- image OSRM (extrait, workflow, visibilité), exemple `curl` route contre vol d'oiseau.

**Acceptance Criteria:**
- Given l'image de données publiée et la PoC démarrée, when on poste neurochirurgie à Thamesmead, then Plumstead est recommandé avec `degraded: false`.
- Given la CI, when « Tests Java » tourne, then le scénario Cucumber « route contre vol d'oiseau » passe contre OSRM en Testcontainers.

## Implementation Notes

- Implémenté directement dans la session (sans sous-agent de code).
- `infra/osrm/Dockerfile` : `ADD --checksum` de l'extrait, prétraitement MLD dans une étape `prepare`, image finale non root (10001) avec `curl` pour la sonde ; 805 Mo. Construite et vérifiée en local (table Thamesmead → Beckton 9 997 m, Plumstead 6 756 m).
- Workflow `osrm-data.yml` : étiquette lue dans `ARG OSRM_DATA_TAG`, actions épinglées aux SHA déjà utilisés par `ci.yml`.
- Domaine : `HospitalRecommender.shortlist` / `byRoad` / `byCrowFlight` ; `RecommendHospital.Settings(candidates, detourFactor)`.
- `OsrmTravelDistance` : `RestClient.builder()` (le module d'autoconfiguration RestClient de Boot 4 n'est pas sur le classpath), `JdkClientHttpRequestFactory` avec délais de connexion et de lecture ; coordonnées en chemin littéral (séparateurs `,` `;` non encodés) ; seul le type d'exception est journalisé (le message contient l'URL).
- Tests : `IntegrationTest` démarre aussi l'image OSRM, délai de routage 5 s en test pour éviter un repli sur un premier appel à froid. Test du contrat déplacé à Londres (spécialité `geriatric-medicine` réservée) car OSRM ne couvre que l'extrait.
- Cucumber : l'étape « les hôpitaux du jeu » attend les identifiants publiés de n'importe quel jeu ; nouveau scénario route contre vol d'oiseau ; Fred Brooks attendu `degraded: false`.
- Vérifié : `./mvnw -B verify` vert (99 tests) ; Compose avec `routing-service` sain ; via edge : Plumstead 6 756 m `degraded: false` ; OSRM arrêté → Beckton `degraded: true` en 90 ms ; aucune coordonnée dans les journaux.
- Le `.env` local de l'utilisateur fixait `MEDHEAD_HOSPITAL_REGISTRY_FIXTURES` à `scenario.json` seul (ancienne valeur de `.env.example`) ; vérification faite en surchargeant la variable, sans modifier le `.env`.

## Plan Change Log

## Review Triage Log

**Passe 1 (lens quick)** — high 0, medium 2, low 4, false 0, maybe-false 0. Aucun intent_gap ni bad_plan : tout en patch.

| # | Constat | Verdict | Route | Preuve / action |
|---|---------|---------|-------|-----------------|
| 1 | `byRoad` exclut une distance routière de 0 m (urgence à la porte de l'hôpital) comme si elle était injoignable | medium | patch | Vérifié : garde `> 0`. Seule une distance absente (`null` d'OSRM) exclut désormais ; test réécrit (0 m gagne, `degraded: false`). |
| 2 | Délai, *k* et coefficient non relayés par Compose, réglables seulement dans le code (AD-14) | low | patch | Vérifié. Trois variables `${…:-défaut}` dans `compose.yaml`, listées dans `.env.example`. |
| 3 | Le workflow réécrit l'étiquette datée depuis n'importe quelle branche | medium | patch | Vérifié. Étape `docker manifest inspect` : étiquette existante = build seul, republication seulement sur `workflow_dispatch` avec `overwrite`. `curl` non épinglé dans l'image : accepté, l'étiquette n'étant plus réécrite. |
| 4 | Image OSRM indisponible en CI avant sa publication et son passage en public ; commentaire `ci.yml` périmé | low | patch | Ordre attendu de l'étape manuelle de la story (décision 2026-12-07) ; commentaire de `ci.yml` corrigé. |
| 5 | Instructions « changer d'extrait » erronées (la somme sha256 n'est pas un `ARG`) | low | patch | Vérifié. Commentaire du Dockerfile et readme corrigés. |
| 6 | *k* sans plafond : au-delà de 99, OSRM répond `TooBig` et tout devient silencieusement dégradé | low | patch | Vérifié (`--max-table-size 100`, requête de *k* + 1 points). `Settings` refuse *k* hors de 1 à 99 au démarrage ; test ajouté. |

Vérification après patchs : `./mvnw -B verify` vert (100 tests) ; `docker compose config` valide ; PoC reconstruite, Plumstead via edge.

## Design Notes

- Extrait daté du 1er janvier : Geofabrik garde ces instantanés annuels, la construction est donc reproductible. Le prétraitement local (OSRM 26.11.0) donne environ 380 Mo de fichiers.
- OSRM impose les coordonnées dans le chemin de sa requête ; cet appel reste sur le réseau `backend`, et ni l'URL ni les coordonnées ne sont journalisées. AD-12 vise l'API publique.
- `annotations=distance` renvoie la longueur de l'itinéraire le plus rapide, c'est-à-dire la distance réellement parcourue.
- En local, les tests peuvent tourner avant la publication : l'image se construit avec `docker build infra/osrm -t ghcr.io/<owner>/medhead-osrm-data:2026-01-01`.

## Verification

**Commands:**
- `docker build infra/osrm -t ghcr.io/antoinelabard/medhead-osrm-data:2026-01-01` -- expected: image construite.
- `./mvnw -B verify` -- expected: BUILD SUCCESS, Cucumber route contre vol d'oiseau vert.
- `docker compose --profile app up -d --wait` puis `curl -sk -X POST https://localhost/api/v1/recommendations -H 'Content-Type: application/json' -d '{"specialty":"neurosurgery","latitude":51.5040,"longitude":0.1160}'` -- expected: Plumstead, `degraded: false`.
