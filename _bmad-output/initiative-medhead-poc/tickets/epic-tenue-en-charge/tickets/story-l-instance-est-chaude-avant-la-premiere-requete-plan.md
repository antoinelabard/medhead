---
title: "L'instance est chaude avant la première requête"
type: feature
ticket: '3'
created: '2026-12-23'
status: ready-for-dev
baseline_revision: ''
route: full
route_source: auto
risk: medium
review: ''
review_source: ''
lenses_ran: []
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/initiative-medhead-poc/tickets/epic-tenue-en-charge/epic-tenue-en-charge.md'
  - '{project-root}/_bmad-output/initiative-medhead-plateforme/architecture-medhead-plateforme/architecture-medhead-plateforme.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Juste après un démarrage, la première recommandation peut retomber sur le vol d'oiseau hors du trajet préchauffé (F17), et le premier envoi Kafka peut dépasser 50 ms et répondre `not-requested`. Le tir mesure alors un chemin dégradé (AD-8), et R3 n'est pas tenu.

**Approach:** Avant de se déclarer prête, l'instance préchauffe OSRM sur toute l'emprise de `bbox.json` et le chemin d'envoi du producteur Kafka jusqu'au leader. Un indicateur `warmUp` du groupe readiness reste hors service tant que le préchauffage n'a pas réussi.

**Décisions (2026-12-23) :**
- OSRM : grille 6 × 6 sur `bbox.json`, chaque point appelé vers ses voisins avec le délai réel de 80 ms ; densité ajustable selon la mesure.
- Échec : réessai en tâche de fond toutes les 1 à 2 s jusqu'au succès, avertissement journalisé ; préchauffage nominal sous 20 s, dans le `start_period` de 30 s.
- Kafka : un envoi accusé au démarrage sur un topic dédié `medhead.recommendation-service.warm-up.v1` (rétention courte, lu par personne), déclaré dans `infra/kafka/topics.yaml` et `contracts/events/`, et ajouté au tableau des topics de l'architecture avec une note datée.

## Boundaries & Constraints

**Always:**
- AD-5 : délai d'accusé de 50 ms et `max.block.ms` aligné, inchangés. AD-8 : délai OSRM de 80 ms et disjoncteur inchangés ; préchauffage OSRM hors disjoncteur.
- AD-7 : readiness = copie rattrapée **et** préchauffage réussi ; échec journalisé sans coordonnées (AD-15).
- Préchauffage borné par tentative, arrêté proprement sur interruption.

**Never:**
- message sur `medhead.beds.bed-reservation-requested.v1` (plan de la story 2.7) ;
- relèvement d'un délai pour masquer le froid ;
- optimisation sous charge (pool de connexions, cache de distances) : story 6 ; profil `load`, JMeter, Grafana : stories 1 et 2 ;
- résolution notée « traitée » dans `deferred-work.md` sans la mesure qui la prouve dans les conditions du constat (leçon L2).

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Démarrage nominal | OSRM et Kafka joignables | readiness UP après le préchauffage ; première recommandation n'importe où dans l'emprise : `degraded: false`, `reservation: requested` | — |
| OSRM injoignable | URL fausse ou conteneur figé | readiness hors service, puis UP au retour d'OSRM | avertissement sans coordonnées, réessai toutes les 1 à 2 s |
| Kafka injoignable | broker absent au démarrage | readiness hors service, puis UP au retour du broker | avertissement avec le seul type d'exception, réessai |
| Après démarrage | instance déjà prête | aucun nouveau préchauffage ; topic des demandes : seuls les messages des recommandations | — |

</frozen-after-approval>

## Code Map

- `services/recommendation-service/src/main/java/com/medhead/recommendation/adapters/out/routing/OsrmWarmUp.java` -- `ApplicationRunner` actuel : un trajet, 5 s, démarrage poursuivi en échec.
- `.../adapters/out/routing/OsrmTravelDistance.java` -- `warmUp()` hors disjoncteur sur un trajet fixe ; `table()` au délai réel.
- `.../adapters/out/reference/ServiceAreaConfiguration.java` -- emprise de `bbox.json`, à réutiliser.
- `.../adapters/out/kafka/KafkaBedReservationPublisher.java` -- `partitionsFor` au démarrage ne couvre ni la connexion au leader ni le premier envoi (mesure 2.7).
- `.../adapters/out/kafka/ReservationProducerConfiguration.java` -- `max.block.ms`, inchangé.
- `.../adapters/in/kafka/LocalViewHealthIndicator.java` -- modèle d'indicateur (`outOfService` + `reason`).
- `src/main/resources/application.yml` -- `readiness.include: readinessState,localView`.
- `src/test/.../routing/ResilienceTest.java` (`@Order(1)` : seulement `degraded: false` près de Fred Brooks), `OsrmCircuitBreakerTest.java`, `support/Containers.java` -- modèles de tests.
- `compose.yaml` (`x-java-readiness` : `start_period` 30 s, 6 × 10 s), `infra/kafka/topics.yaml`, `.github/workflows/ci.yml` (E2E `--wait-timeout 900`).

## Tasks & Acceptance

**Execution:**
- [ ] `.../routing/OsrmWarmUp.java`, `OsrmTravelDistance.java` -- grille 6 × 6 au délai réel ; réussite seulement si chaque zone répond dans le délai ; réessais en tâche de fond.
- [ ] `.../adapters/out/kafka/` -- classe de préchauffage : un envoi accusé sur `medhead.recommendation-service.warm-up.v1`, réessayé jusqu'au succès.
- [ ] `infra/kafka/topics.yaml`, `contracts/events/recommendation-service-warm-up.v1.schema.json` -- topic à rétention courte et schéma.
- [ ] `architecture-medhead-plateforme.md` -- ligne du topic dans le tableau d'AD-4, note datée 2026-12-23 (aucun lecteur, sert au préchauffage).
- [ ] `.../adapters/` + `application.yml` -- indicateur `warmUp` dans le groupe readiness, hors service tant qu'un des deux préchauffages n'a pas réussi.
- [ ] Tests unitaires -- faux serveur : grille couverte, zone lente → échec puis réessai, interruption ; indicateur.
- [ ] `ResilienceTest.java` -- `@Order(1)` : premières recommandations dans plusieurs zones éloignées (dont près de Thamesmead) → `degraded: false` **et** `requested` ; topic des demandes : seuls les messages des recommandations.
- [ ] Test d'intégration de readiness -- OSRM injoignable → hors service sur 8081, puis UP à son retour.
- [ ] `readme.md` -- section « Tenue en charge » : instance chaude, sens de « non prête ».
- [ ] `_bmad-output/initiative-medhead-poc/deferred-work.md` -- F17 et premier envoi Kafka : résolution avec la mesure de la Verification.

**Acceptance Criteria:**
- Given la CI, when « Tests Java » tourne, then la matrice et la première recommandation `degraded: false`, `requested` dans des zones éloignées sont prouvées.
- Given la pile de démo, when on redémarre `recommendation-service` puis recommande près de Thamesmead dès qu'il est sain, then `degraded: false` et `requested`, sur quatre redémarrages.
- Given `tests/load/run.sh`, when on lit le rapport, then les premières requêtes ne comptent aucune réponse `degraded` ni `not-requested`.
- Given le job E2E, when il démarre la pile, then `--wait` réussit, `--wait-timeout` inchangé.

## Implementation Notes

## Plan Change Log

## Review Triage Log

## Design Notes

- Spring Boot passe `readinessState` à UP après les `ApplicationRunner`, même en échec : d'où l'indicateur dédié, valable aussi en tâche de fond.
- Hypothèse à vérifier d'abord (L2) : F17 vient de pages de données OSRM froides hors du trajet préchauffé. Reproduire : redémarrer `routing-service` et `recommendation-service`, puis appeler près de Thamesmead.
- Un seul broker : une connexion couvre les partitions du leader. La fermeture des connexions inactives (`connections.max.idle.ms`) n'est pas couverte : à relever pour la story 6.

## Verification

**Commands:**
- `./mvnw -B verify` -- expected: BUILD SUCCESS, `ResilienceTest` et le test de readiness verts.
- `docker compose --profile app up -d --build --wait`, puis 4 × `docker compose restart recommendation-service` et une première recommandation près de Thamesmead via `edge` (jeton `medhead-load-test`) -- expected: `degraded: false`, `requested`.
- `docker compose stop routing-service`, puis redémarrage de `recommendation-service` -- expected: readiness hors service (8081, depuis `backend`) ; UP après `docker compose start routing-service`.
- `tests/load/run.sh` -- expected: aucune réponse `degraded` ni `not-requested` en début de rapport.
