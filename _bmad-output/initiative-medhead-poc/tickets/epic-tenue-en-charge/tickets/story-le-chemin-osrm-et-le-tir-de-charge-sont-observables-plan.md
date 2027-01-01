---
title: "Le chemin OSRM et le tir de charge sont observables"
type: feature
ticket: '9'
created: '2027-01-01'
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

**Problem:** Au tir de référence du 2026-12-30, rien côté serveur ne montre la latence des appels à OSRM ni la part `degraded` (comptée seulement par les libellés JMeter) ; le modèle ouvert de JMeter crée un fil, donc une connexion, par arrivée ; le début du tir n'est pas compté à part. La story 6 ne peut pas choisir ses leviers sur ces mesures.

**Approach:** Ajouter les métriques serveur et leurs panneaux Grafana, passer JMeter à des connexions réutilisées à cadence imposée, compter les 1 000 premières requêtes dans `run.sh`, puis jouer et consigner un nouveau tir de référence. Aucune optimisation.

**Décisions (2027-01-01) :**
- Métriques préfixées `medhead_`, étiquette `service`, port 8081 seul, sans coordonnée : un histogramme de la latence des appels à OSRM (seuil à 80 ms, issue `ok` / `timeout` / `error` / `rejected` pour un disjoncteur ouvert) et un compteur des réponses de recommandation par `degraded` et `reservation` (`requested` / `not-requested`).
- JMeter : groupe de fils en nombre fixe qui bouclent avec connexions réutilisées (keep-alive), cadence imposée par un minuteur de débit à arrivées aléatoires (montée puis palier, mêmes paramètres `rate`, `ramp-up`, `hold` qu'aujourd'hui) ; le jeton est demandé avant que la cadence démarre. Le readme dit la différence avec le modèle ouvert.
- `run.sh` : comptes `degraded` et `not-requested` des 1 000 premières requêtes de recommandation dans la synthèse, à part du palier ; limites de l'instance (`cpus`, `mem_limit` lus par `docker inspect`) dans `run.txt`.
- Tir de référence joué par l'agent, qui arrête la pile de démonstration (projet `medhead`) avant et la relance après, sans consulter l'utilisateur.

## Boundaries & Constraints

**Always:**
- AD-15 : métriques sur 8081 seulement, aucune coordonnée dans les étiquettes ni les journaux ; `/actuator/prometheus` toujours en 404 par `edge`.
- Libellés JMeter existants (`recommendation`, `-degraded`, `-not-requested`) et fenêtre du palier de `run.sh` : inchangés, pour comparer avec le tir du 2026-12-30.
- Préchauffage de la story 3 hors des métriques de réponses (il n'appelle pas le service de recommandation) ; ses appels OSRM peuvent apparaître dans l'histogramme.

**Never:**
- changer un comportement de `recommendation-service` : client HTTP, délais, disjoncteur, candidats, producteur Kafka, JVM (story 6) ;
- toucher `infra/osrm/` ou l'image de données OSRM ;
- versionner `tests/load/results/`.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Appel OSRM réussi | réponse en 30 ms | histogramme, issue `ok` | — |
| Délai dépassé | OSRM > 80 ms | issue `timeout`, réponse `degraded` comptée | repli à vol d'oiseau inchangé |
| Disjoncteur ouvert | appel refusé sans requête | issue `rejected`, aucune latence HTTP mesurée à tort | — |
| Réservation refusée | accusé Kafka > 50 ms | compteur `reservation=not-requested` | — |
| Tir court | moins de 1 000 requêtes | synthèse dit le nombre réellement compté | — |
| Cadence impossible | fils tous occupés | la synthèse signale un débit servi inférieur à la cible | — |

</frozen-after-approval>

## Code Map

- `services/recommendation-service/.../adapters/out/routing/OsrmTravelDistance.java` -- l.42-55 client et `CircuitBreaker.of("osrm")`, l.68-71 journalisation des échecs, l.90-113 appel `/table/v1/driving` : point de l'histogramme ; `warmUp()` l.81 contourne le disjoncteur.
- `.../application/RecommendHospital.java` l.91-102 -- repli `byCrowFlight`, `degraded=true` : le compteur des réponses va dans l'adaptateur web ou un port de métrique, jamais de Micrometer dans `domain`/`application` (ArchUnit).
- `.../adapters/out/kafka/KafkaBedReservationPublisher.java` l.240-259 -- modèle du compteur `medhead.reservation.publish.failures` (étiquette `service`).
- `src/main/resources/application.yml` l.87-111 -- actuator sur 8081, histogrammes `http.server.requests` : ajouter le seuil 80 ms pour l'histogramme OSRM.
- `infra/grafana/dashboards/tenue-en-charge.json` -- 4 panneaux 12×9 ; les nouveaux à y=18.
- `tests/load/recommendation.jmx` -- `OpenModelThreadGroup` l.91-96, échantillonneur HttpClient4 `use_keepalive=true` l.125-147, post-traitement des libellés l.149-170 : à garder.
- `tests/load/run.sh` -- `run.txt` l.148-159, fenêtre du palier l.225-226, rapport l.227-239, synthèse awk l.246-283, garde des secrets l.84-96.
- `compose.yaml` l.192-196 -- sysctls « une connexion par arrivée » du service `jmeter` : retirer s'ils ne servent plus.
- `tests/e2e/smoke.spec.ts` -- `/actuator/prometheus` en 404 : inchangé.

## Tasks & Acceptance

**Execution:**
- [ ] `OsrmTravelDistance.java` + test -- histogramme des appels par issue, seuil 80 ms.
- [ ] `adapters/in/web/RecommendationsController.java` + test -- compteur des réponses par `degraded` et `reservation`.
- [ ] `tenue-en-charge.json` -- panneaux latence OSRM p95/p99 face à 80 ms et part `degraded`.
- [ ] `recommendation.jmx`, `compose.yaml` (`jmeter`) -- fils fixes, keep-alive, minuteur de débit aléatoire ; nombre de fils paramétrable.
- [ ] `run.sh` -- comptes des 1 000 premières requêtes, débit servi face à la cible, limites de l'instance dans `run.txt`.
- [ ] `readme.md` -- modèle de charge, nouvelles métriques, lecture des comptes du début du tir.
- [ ] Tir de référence par défaut, démo arrêtée -- chiffres et goulot dans Implementation Notes.

**Acceptance Criteria:**
- Given un tir par défaut, when le palier tourne, then Grafana montre la latence OSRM et la part `degraded`, et la part `degraded` serveur concorde à 1 % près avec les libellés JMeter.
- Given un tir par défaut, then le nombre de connexions TCP ouvertes par JMeter vers l'instance reste de l'ordre du nombre de fils (`ss` dans le conteneur `jmeter`), pas du nombre de requêtes.
- Given `./mvnw verify`, les E2E et la CI, then tout est vert.

## Implementation Notes

## Plan Change Log

## Review Triage Log

## Design Notes

- Le minuteur *Precise Throughput Timer* garde des arrivées aléatoires (Poisson) à cadence imposée ; le nombre de fils doit dépasser débit × latence au pire (par exemple 300 pour 800 req/s et des réponses jusqu'à 350 ms), sinon la cadence dépend des réponses : la synthèse doit le signaler.
- Tir du 2026-12-30 à comparer : p99 304 ms, 98 % `degraded` au palier, `not-requested` de 2,4 à 14 %.

## Verification

**Commands:**
- `./mvnw -B -pl services/recommendation-service verify` -- expected: vert, ArchUnit compris.
- `tests/load/run.sh --keep` (démo arrêtée par l'agent, relancée après), puis `curl -s localhost:8081/actuator/prometheus | grep medhead_` dans le réseau du projet `medhead-load` -- expected: métriques présentes, sans coordonnée ; puis `docker compose -p medhead-load --profile load --profile observability down -v`.
- `gh pr checks` -- expected: tous verts.

**Manual checks:**
- Grafana pendant le tir : les deux nouveaux panneaux suivent le tir.
