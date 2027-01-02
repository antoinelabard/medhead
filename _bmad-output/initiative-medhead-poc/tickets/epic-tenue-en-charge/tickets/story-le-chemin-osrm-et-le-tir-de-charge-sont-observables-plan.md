---
title: "Le chemin OSRM et le tir de charge sont observables"
type: feature
ticket: '9'
created: '2027-01-01'
status: built
baseline_revision: 'b256b7cb5d0aac95c544ec43cdad363af89de986'
route: full
route_source: auto
risk: medium
review: quick
review_source: pinned
lenses_ran: [quick]
review_loop_iteration: 0
followup_review_recommended: false
deferred: []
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
- [x] `OsrmTravelDistance.java` + test -- histogramme des appels par issue, seuil 80 ms.
- [x] `adapters/in/web/RecommendationsController.java` + test -- compteur des réponses par `degraded` et `reservation`.
- [x] `tenue-en-charge.json` -- panneaux latence OSRM p95/p99 face à 80 ms et part `degraded`.
- [x] `recommendation.jmx`, `compose.yaml` (`jmeter`) -- fils fixes, keep-alive, minuteur de débit aléatoire ; nombre de fils paramétrable.
- [x] `run.sh` -- comptes des 1 000 premières requêtes, débit servi face à la cible, limites de l'instance dans `run.txt`.
- [x] `readme.md` -- modèle de charge, nouvelles métriques, lecture des comptes du début du tir.
- [x] Tir de référence par défaut, démo arrêtée -- chiffres et goulot dans Implementation Notes.

**Acceptance Criteria:**
- Given un tir par défaut, when le palier tourne, then Grafana montre la latence OSRM et la part `degraded`, et la part `degraded` serveur concorde à 1 % près avec les libellés JMeter.
- Given un tir par défaut, then le nombre de connexions TCP ouvertes par JMeter vers l'instance reste de l'ordre du nombre de fils (`ss` dans le conteneur `jmeter`), pas du nombre de requêtes.
- Given `./mvnw verify`, les E2E et la CI, then tout est vert.

## Implementation Notes

**Code (2027-01-01/02).**
- `OsrmTravelDistance` : minuteur Micrometer `medhead.routing.osrm.calls` (Prometheus `medhead_routing_osrm_calls_seconds`), étiquettes `service` et `outcome` (`ok`, `timeout`, `error`, `rejected`), quatre séries déclarées au démarrage. Mesure autour de `table()` (requête + lecture), donc préchauffage compris ; `rejected` enregistré avec une durée nulle dans le `catch (CallNotPermittedException)`. `timeout` = `HttpTimeoutException` dans la chaîne des causes **ou** échec survenu après le délai (voir Plan Change Log). Aucun changement de comportement : mêmes exceptions, même disjoncteur, même client. Constructeur `(RoutingProperties, MeterRegistry)` : les quatre tests qui l'instancient passent un `SimpleMeterRegistry`.
- `RecommendationsController` : compteur `medhead.recommendations` (`medhead_recommendations_total`), étiquettes `service`, `degraded` (`true`/`false`), `reservation` (`requested`/`not-requested`), quatre séries déclarées d'avance ; incrémenté pour chaque `Recommended`, jamais pour un refus 422. Micrometer reste dans les adaptateurs (ArchUnit vert).
- `application.yml` : `percentiles-histogram` et `slo` pour `medhead.routing.osrm.calls`, seuil `${MEDHEAD_RECOMMENDATION_SERVICE_ROUTING_TIMEOUT:80ms}` (bucket `le="0.08"` par défaut).
- Tests : `OsrmTravelDistanceTest` (+4 : ok, timeout d'en-têtes et erreurs, corps coupé par le délai de lecture → `timeout`, disjoncteur ouvert → `rejected` à durée nulle), `RecommendationsControllerMetricsTest` (nouveau, sans Spring : comptes par étiquette, refus non comptés, aucune autre étiquette), `ManagementEndpointsTest` (+1 : séries exposées sur 8081, bucket `le="0.08"`, étiquettes des lignes `medhead_` limitées à `service`, `outcome`, `degraded`, `reservation`, `le`). `/actuator/prometheus` sur 8080 reste en 404 (test existant inchangé).
- Tableau de bord : panneau 5 « Latence des appels à OSRM p95 et p99 (délai 80 ms) » (`outcome!="rejected"`, ligne 0,08 s), panneau 6 « Part des réponses degraded et not-requested » (ligne 1 %), à y=18 ; description du panneau 3 mise à jour.
- `recommendation.jmx` : `ThreadGroup` de `${__P(threads,300)}` fils, boucle infinie, même utilisateur d'une itération à l'autre (pas de remise à zéro du client HTTP, keep-alive déjà actif), ordonnanceur de durée `rampUp + hold` ; minuteur JSR223 Groovy commun : processus de Poisson non homogène (intensité `rate × t / rampUp` puis `rate`), tiré par inversion de l'intensité cumulée, calendrier compté depuis `JMeterContextService.getTestStartTime()` (début du test = début de la demande de jeton), comme l'ancien modèle ouvert : la fenêtre du palier de `run.sh` est inchangée. Au-delà de montée + palier, délai d'un jour : JMeter arrête le fil (délai au-delà de la fin du groupe). Libellés et post-traitement inchangés.
- `compose.yaml` : `sysctls` du service `jmeter` retirés (plus d'une connexion par arrivée). `tests/load/Dockerfile` : commentaire du tas mis à jour (tas inchangé).
- `run.sh` : option `--threads` (300), passée en `-Jthreads` et consignée dans `arguments` ; `run.txt` porte `instance mesurée : cpus 2, mem_limit 1.00 Gio` (lu par `docker inspect` sur `HostConfig.NanoCpus` / `Memory`) ; ligne « Début du tir (1000 premières requêtes) : degraded …, not-requested … » avant le résumé du palier (requêtes triées par heure de départ, jeton écarté ; tir court : nombre réel compté et attendu) ; débit servi < 95 % de la cible : ligne « Attention » avec les fils et le nombre de fils occupés estimé (débit visé × temps moyen) et la cause probable. Tout le mode tmpfs de la story 11 est intact.
- `readme.md` : modèle de charge et différence avec le modèle ouvert, nouvelles métriques, nouveaux panneaux, lecture des comptes du début du tir, `--threads`, limites dans `run.txt`.

**Vérification.**
- `./mvnw -B -pl services/recommendation-service verify` : BUILD SUCCESS, 141 tests, 0 échec (ArchUnit compris), après la dernière modification.
- Tir court de contrôle (`--ramp-up 20 --hold 40 --rate 300`, `tests/load/results/20270101T224024Z`) : 301 req/s servies au palier, les 300 fils s'arrêtent seuls en fin de palier ; il a révélé un SIGPIPE (`sort | head` sous `pipefail`, sortie 141) corrigé avant le tir de référence.
- E2E non joués en local (pile de démonstration à reconstruire) : `tests/e2e/smoke.spec.ts` et `edge` inchangés ; la CI les joue.
- Métriques dans le réseau du projet `medhead-load` (depuis le conteneur Prometheus, `wget http://recommendation-service-load:8081/actuator/prometheus`) : `medhead_recommendations_total` (4 séries), `medhead_reservation_publish_failures_total`, `medhead_routing_osrm_calls_seconds_{bucket,count,sum,max}` ; étiquettes présentes sur les lignes `medhead_` : `degraded`, `le`, `outcome`, `reservation`, `service` seulement. `/actuator/prometheus` sur 8080 : 404.

**Tir de référence** — `tests/load/results/20270101T224540Z` (non versionné), `tests/load/run.sh --keep` (valeurs par défaut : montée 120 s, palier 300 s, 800 req/s, 300 fils ; `--keep` seulement pour interroger Prometheus après le palier, puis `down -v`), PostgreSQL et Kafka en tmpfs, pile de démonstration arrêtée (relancée après), 4 CPU / 15,5 Gio, 11,5 Gio disponibles au départ, `instance mesurée : cpus 2, mem_limit 1.00 Gio`, commit `b256b7c` + modifications locales de cette story (avant la correction de l'issue `timeout`, sans effet sur les latences ni les comptes).

| Palier (22:47:44 → 22:52:43 UTC) | requêtes | débit | p95 | p99 |
|---|---|---|---|---|
| Total | 239 180 | 800,2 req/s (cible 800) | 80 ms | 146 ms |
| `recommendation` (nominale) | 5 468 | 18,6 | 280 ms | 339 ms |
| `recommendation-degraded` | 228 851 | 765,9 | 72 ms | 144 ms |
| `recommendation-degraded-not-requested` | 4 829 | 16,4 | 457 ms | 487 ms |
| `recommendation-not-requested` | 32 | 0,1 | 193 ms | 195 ms |

- Erreurs : 0,00 % (toutes les réponses en 200, côté serveur aussi). `degraded` : 233 680 (97,70 %) ; `not-requested` : 4 861 (2,03 %). Critère NON tenu (réponses `degraded`, `not-requested` ≥ 1 %) ; la cadence l'est : débit servi = cible.
- Début du tir (1 000 premières requêtes, montée comprise) : `degraded` 2 (0,20 %), `not-requested` 0.
- Latence serveur `http.server.requests` sur le palier (Prometheus) : p95 105 ms, p99 259 ms.
- Appels à OSRM sur le palier (`medhead_routing_osrm_calls_seconds`, `increase[300s]` à la fin du palier) : `rejected` 231 078 (96,3 % des appels : disjoncteur ouvert ; 71 ouvertures et 70 fermetures dans le journal sur tout le tir), `ok` 5 526, `timeout` 1 900, `error` 1 560 ; soit ~9 000 requêtes HTTP réelles à OSRM en 300 s (~30/s). Les `error` de ce tir sont des délais de lecture du corps (journal : 2 479 « OSRM table request failed (RestClientException) » et 1 998 « (ResourceAccessException) » sur tout le tir, aucun autre type ; 3 seulement sous 80 ms dans l'histogramme) : avec la correction, ~3 457 `timeout` et ~3 `error`. Latence des appels réellement émis (hors `rejected`) : p95 284 ms, p99 464 ms ; 60,5 % sous 80 ms. `ok` : médiane 38 ms, p95 76 ms, moyenne 40 ms. Délais dépassés : moyenne 165 ms, médiane 130 ms, pour un délai configuré de 80 ms (le client du JDK abandonne en moyenne à ~2 × le délai) ; maximum observé 0,53 à 0,56 s.
- CPU et mémoire (10 relevés `docker stats` pendant le palier, 22:47:46 → 22:51:54) : instance 107 à 124 % (sur 200 % autorisés ; `process_cpu_usage` moyen 0,58 des 2 CPU, max 0,70 ; cgroup : 59 périodes bridées sur 4 533), mémoire du conteneur 953 à 992 Mio sur 1 Gio (tas utilisé ~260 Mo sur 778 Mo max ; JVM en Serial GC : 314 GC mineurs, 2,64 s de pause cumulée sur 300 s, aucun GC majeur) ; `routing-service` 0 % sur 7 relevés, 14 à 22 % sur 3 ; `hospital-registry` 54 à 74 % ; PostgreSQL 56 à 80 % ; Kafka 22 à 95 % ; JMeter 30 à 38 % (915 Mio) ; somme des conteneurs 324 à 374 % sur les 400 % de la machine.
- Goulot (constats, sans optimisation) : le chemin OSRM, comme le 2026-12-30, mais pas OSRM lui-même : `routing-service` est presque inactif pendant que les appels émis dépassent souvent 80 ms (p95 284 ms) et que les délais se déclenchent à ~2 × 80 ms. Le disjoncteur (50 % d'échecs sur 10 appels) s'ouvre donc en boucle et 96 % des recommandations passent au vol d'oiseau sans appel. L'instance n'est pas bridée par son quota (~1,15 CPU sur 2) ; la machine est proche de la saturation (jusqu'à ~3,7 CPU sur 4 occupés par les conteneurs), ce qui peut retarder l'ordonnancement des fils du client HTTP et de son minuteur. La mémoire du conteneur frôle la limite (tas loin de son maximum). `not-requested` : 4 861 au palier, `medhead_reservation_publish_failures_total` +3 994 sur la fenêtre. Pistes à trancher dans la story 6 : client HTTP vers OSRM (pool, délai effectif), réglage du disjoncteur, CPU de la machine, mémoire/GC de la JVM.

**Critères d'acceptation.**
- AC1, Grafana et concordance : tenu. Pendant le palier, l'API HTTP de Grafana (`/api/dashboards/uid/medhead-tenue-en-charge` : 6 panneaux servis ; `/api/ds/query` avec les requêtes des panneaux 5 et 6, sur les 2 dernières minutes, à 22:48:24 et 22:50:19) renvoie 25 points par série : OSRM p95 0,134–0,409 s, p99 0,154–0,440 s ; part `degraded` 0,972–0,991, `not-requested` 0,001–0,075. Concordance sur le palier : JMeter = libellés du rapport (fenêtre de `run.sh` : heures de départ de 22:47:44 à 22:52:43, soit 300 s) : 233 680 `degraded` sur 239 180 = **97,700 %** ; serveur = différence de `medhead_recommendations_total` entre les relevés Prometheus de 22:47:42,841 et 22:52:42,841 (dernier relevé ≤ début et ≤ fin du palier, 300 s, décalé de ~1,2 s) : 234 398 sur 239 898 = **97,708 %** ; écart 0,008 point (< 1 %). Par série : nominales 5 468 / 5 468, `not-requested` seules 32 / 32, `degraded`+`not-requested` 5 201 / 4 829, `degraded` seules 229 197 / 228 851 ; `not-requested` 2,18 % serveur contre 2,03 % JMeter.
- AC2, connexions : tenu. `ss` absent de l'image `medhead/jmeter` ; comptage dans `/proc/net/tcp` et `/proc/net/tcp6` du conteneur `medhead-load-jmeter-test` (`docker exec … cat`), sockets vers le port 8080 (`:1F90`), 10 relevés pendant le palier : ESTABLISHED 300, 282, 300, 300, 300, 300, 300, 300, 299, 300 (300 fils) ; TIME_WAIT 113 à 394 (reconnexions : Tomcat ferme une connexion après 100 requêtes par défaut, soit ~8 par seconde à 800 req/s, déduction non mesurée) ; ~240 000 requêtes au palier. Ancien modèle : une connexion par requête.
- AC3, `verify`, E2E, CI : `verify` vert en local ; E2E et CI non joués ici (pas de push) : à constater sur la PR (`gh pr checks`).

## Plan Change Log

- 2027-01-01 — Minuteur JSR223 Groovy (arrivées de Poisson, montée puis palier) au lieu du *Precise Throughput Timer* cité dans les Design Notes : celui-ci ne tient qu'un débit constant, sans montée, et le greffon *Throughput Shaping Timer* n'est pas dans l'image. Même intention (fils fixes, keep-alive, cadence imposée aléatoire, mêmes `rate`, `ramp-up`, `hold`).
- 2027-01-02 — Issue `timeout` étendue aux échecs survenus après le délai : le tir de référence a montré que le délai de lecture du corps (Spring `JdkClientHttpRequest`) coupe le flux sans `HttpTimeoutException` et tombait en `error` ; test ajouté (corps retardé). Correction après le tir : ses `error` sont relus comme délais dans les notes.
- 2027-01-01 — `run.sh` : comptage du début du tir sans `head` (SIGPIPE sous `pipefail` vu au tir court de contrôle).
- 2027-01-01 — Hors Code Map : `ManagementEndpointsTest` (exposition des nouvelles séries), `tests/load/Dockerfile` (commentaire seul).

## Review Triage Log

### 2027-01-02 — Review pass
- verdicts: 6 findings — high 0, medium 1, low 4, false 1, maybe-false 0
- findings:
  - `[false]` `[reject]` Critère 3 (E2E et CI) sans preuve — la PR n'existait pas encore ; la fusion automatique attend ses vérifications, contrôlées avant la suite de la chaîne.
  - `[medium]` `[patch]` `isTimeout` teste la durée avant le type : une réponse d'erreur HTTP ou un échec reçu après 80 ms au total (connexion comprise) est compté `timeout` ; `error` sous-estimé en charge, et le test 500/`NoTable` dépend du temps sur une CI lente — une `RestClientResponseException` dans la chaîne reste `error` quelle que soit la durée, `HttpTimeoutException` reste `timeout`, la durée ne départage que les autres échecs de lecture ; `NoTable` est levé par `parse`, hors de cette classification ; verify vert.
  - `[low]` `[patch]` readme : « ouverture de connexion comprise » contredit le nouveau modèle à connexions réutilisées — remplacé par « réseau et file d'attente de Tomcat compris ».
  - `[low]` `[patch]` readme : « p99 collé à 80 ms » alors que les appels hors délai sont comptés avec leur durée réelle (~2 × le délai au tir de référence) — reformulé : un p99 au-delà de 80 ms signale des appels hors délai.
  - `[low]` `[patch]` readme : la fermeture par Tomcat après 100 requêtes présentée comme la cause des `TIME_WAIT`, non mesurée — dite explication probable, non mesurée.
  - `[low]` `[patch]` `run.sh` : « d une autre cause » sans apostrophe dans l'avertissement de débit — `\047` dans le programme awk, vérifié.

## Auto Run Result

- **Résumé** : métriques serveur `medhead_routing_osrm_calls_seconds` (issues `ok`/`timeout`/`error`/`rejected`, seuil au délai OSRM) et `medhead_recommendations_total` (`degraded`, `reservation`), panneaux Grafana 5 et 6 ; JMeter à 300 fils fixes, keep-alive, arrivées aléatoires à cadence imposée (minuteur JSR223, montée puis palier) ; `run.sh` : `--threads`, limites de l'instance dans `run.txt`, comptes des 1 000 premières requêtes, alerte de débit servi ; tir de référence consigné. Aucun comportement de `recommendation-service` modifié.
- **Fichiers** : `OsrmTravelDistance.java`, `RecommendationsController.java`, `application.yml`, tests (`OsrmTravelDistanceTest`, `RecommendationsControllerMetricsTest` nouveau, `ManagementEndpointsTest`, constructeurs adaptés), `tenue-en-charge.json`, `recommendation.jmx`, `compose.yaml` (sysctls de `jmeter` retirés), `run.sh`, `readme.md`, `tests/load/Dockerfile` (commentaire).
- **Revue** : 5 correctifs (1 medium, 4 low), 0 report, 1 rejet (`false` : CI à constater sur la PR).
- **Revue de suivi recommandée** : non (aucun high, un seul medium corrigé) ; correctifs : high 0, medium 1, low 4.
- **Vérification** : `./mvnw -B -pl services/recommendation-service verify` vert (141 tests, ArchUnit compris), avant et après les correctifs ; tir de référence `tests/load/results/20270101T224540Z` : 800,2 req/s, p99 146 ms, 0 % d'erreurs, 97,70 % `degraded` (serveur 97,708 %), 2,03 % `not-requested`, 282 à 300 connexions pour 300 fils.
- **Risques résiduels** : le tir de référence a été classé avant le correctif de `isTimeout` (1 560 `error` qui sont des délais de lecture, voir Implementation Notes) ; retard du consommateur du registre non relevé à ce tir (réserve de la story 10 à vérifier pendant la story 6).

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
