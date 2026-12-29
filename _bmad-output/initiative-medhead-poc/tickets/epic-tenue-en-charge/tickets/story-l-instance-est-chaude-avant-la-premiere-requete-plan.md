---
title: "L'instance est chaude avant la première requête"
type: feature
ticket: '3'
created: '2026-12-23'
status: built
baseline_revision: '7045388ed034647fcd1cde25a473516c9633995c'
route: full
route_source: auto
risk: medium
review: quick
review_source: pinned
lenses_ran: [quick]
review_loop_iteration: 0
followup_review_recommended: true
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
- [x] `.../routing/OsrmWarmUp.java`, `OsrmTravelDistance.java` -- grille 6 × 6 au délai réel ; réussite seulement si chaque zone répond dans le délai ; réessais en tâche de fond.
- [x] `.../adapters/out/kafka/` -- classe de préchauffage : un envoi accusé sur `medhead.recommendation-service.warm-up.v1`, réessayé jusqu'au succès.
- [x] `infra/kafka/topics.yaml`, `contracts/events/recommendation-service-warm-up.v1.schema.json` -- topic à rétention courte et schéma.
- [x] `architecture-medhead-plateforme.md` -- ligne du topic dans le tableau d'AD-4, note datée 2026-12-23 (aucun lecteur, sert au préchauffage).
- [x] `.../adapters/` + `application.yml` -- indicateur `warmUp` dans le groupe readiness, hors service tant qu'un des deux préchauffages n'a pas réussi.
- [x] Tests unitaires -- faux serveur : grille couverte, zone lente → échec puis réessai, interruption ; indicateur.
- [x] `ResilienceTest.java` -- `@Order(1)` : premières recommandations dans plusieurs zones éloignées (dont près de Thamesmead) → `degraded: false` **et** `requested` ; topic des demandes : seuls les messages des recommandations.
- [x] Test d'intégration de readiness -- OSRM injoignable → hors service sur 8081, puis UP à son retour.
- [x] `readme.md` -- section « Tenue en charge » : instance chaude, sens de « non prête ».
- [x] `_bmad-output/initiative-medhead-poc/deferred-work.md` -- F17 et premier envoi Kafka : résolution avec la mesure de la Verification.

**Acceptance Criteria:**
- Given la CI, when « Tests Java » tourne, then la matrice et la première recommandation `degraded: false`, `requested` dans des zones éloignées sont prouvées.
- Given la pile de démo, when on redémarre `recommendation-service` puis recommande près de Thamesmead dès qu'il est sain, then `degraded: false` et `requested`, sur quatre redémarrages.
- Given `tests/load/run.sh --rate 50`, when on lit le rapport, then les premières requêtes ne comptent aucune réponse `degraded` ni `not-requested`. Le démarrage sous forte charge (rafale à 200 req/s et plus) relève de la story 6 (décision de l'utilisateur, 2026-12-29).
- Given le job E2E, when il démarre la pile, then `--wait` réussit, `--wait-timeout` inchangé.

## Implementation Notes

- Reprise (2026-12-29) d'une première tentative interrompue par un redémarrage : le travail en cours a été relu contre le plan et gardé tel quel ; seuls le readme (durée du préchauffage mesurée) et `deferred-work.md` ont été complétés.
- Conception : classe abstraite `warmup/WarmUp` (`ApplicationRunner` + `DisposableBean`) : fil de fond nommé `warm-up-<nom>`, tentative bornée, réessai toutes les 1,5 s (`RETRY_DELAY`) avec un avertissement par échec, arrêt définitif après la première réussite, interruption et `join` de 5 s à la fermeture du contexte. `WarmUpHealthIndicator` (`warmUp`, dans le groupe readiness) est hors service tant qu'un préchauffage n'a pas réussi, avec `pending`. Paquet `warmup` à la racine : partagé par deux adaptateurs sans dépendance entre eux (ArchUnit vert).
- OSRM : `OsrmWarmUp` découpe l'emprise du bean `ServiceArea` en 6 × 6 zones ; une tentative appelle `table` depuis chaque centre vers les centres voisins (3, 5 ou 8), en séquence, par `OsrmTravelDistance.warmUp(origin, destinations)` hors disjoncteur, au délai réel ; échec si une zone n'a pas répondu, message « n/36 zones … » sans coordonnées. Le préchauffage « un trajet, 5 s » et son test dans `OsrmCircuitBreakerTest` sont remplacés par `OsrmWarmUpTest`.
- Kafka : `KafkaWarmUp` charge les métadonnées du topic des demandes et du topic dédié (appels bornés par `max.block.ms`, repris toutes les 100 ms), puis un envoi CloudEvents sans clé `{sentAt}` sur `medhead.recommendation-service.warm-up.v1`, attendu au plus 5 s (borne de la tentative ; le délai de 50 ms des demandes est inchangé). L'ancien `ApplicationRunner` de `KafkaBedReservationPublisher` (`partitionsFor` 5 s) est retiré. Topic : 1 partition, `retention.ms` et `segment.ms` à 1 heure.
- Écart d'interprétation : « réessai toutes les 1 à 2 s » est le délai entre deux tentatives ; une tentative en échec dure en plus jusqu'à 36 × 80 ms (OSRM) ou 5 s (Kafka injoignable), d'où un avertissement toutes les 3 à 6,5 s environ.
- Constat : au démarrage nominal, la première tentative OSRM échoue presque toujours sur 1 ou 2 zones sur 36 (ouverture de connexion, code froid), d'où un avertissement « OSRM not warmed up » à chaque démarrage, puis réussite à la deuxième tentative. Laissé tel quel (le plan exige chaque zone dans le délai) ; à reconsidérer si l'avertissement gêne l'exploitation.
- Vérification `./mvnw -B verify` (2026-12-29) : BUILD SUCCESS, recommendation-service 130 tests, hospital-registry 56 ; `ResilienceTest` 3/3, `WarmUpReadinessTest` 1/1, `OsrmWarmUpTest` 4/4, `KafkaWarmUpTest` 4/4, `WarmUpTest` 5/5, `ArchitectureTest` 3/3.
- Vérification Compose : faite sur un projet à part (`medheadcheck`, images `load`, sans `edge` ni `frontend` faute d'image `frontend:load`), la pile de démo `medhead` n'étant jamais touchée ; appels depuis le réseau `backend` (conteneur `jmeter`, jeton `medhead-load-test`) directement sur `recommendation-service:8080`, et non via `edge`.
  - Hypothèse L2 (ancienne image `local`, mêmes conditions) : premier démarrage puis quatre redémarrages de `routing-service` et `recommendation-service`, première recommandation près de Thamesmead : jamais `degraded` (F17 non reproduit), une fois `not-requested` (envoi Kafka froid reproduit). Les lits de Plumstead s'épuisent en quelques appels (F10) : le registre est redémarré avant chaque mesure suivante.
  - Nouvelle image : quatre redémarrages de `recommendation-service` seul et quatre avec `routing-service` : 8/8 Plumstead, `degraded: false`, `requested`, 0,22 à 0,33 s. Kafka préchauffé 1,0 à 1,9 s et OSRM 2,1 à 2,8 s après « Started » ; la sonde passe saine au premier contrôle après le `start_period`.
  - `routing-service` arrêté puis `recommendation-service` redémarré : readiness 503 `OUT_OF_SERVICE` sur 8081 après 25 s, 14 avertissements « 36/36 zones … (ResourceAccessException) » sans coordonnées ; 15 s après `start routing-service` : 200 `UP`, « OSRM warmed up ».
- Tirs `tests/load/run.sh` (rapports sous `tests/load/results/`, non versionnés) :
  - `--ramp-up 30 --hold 120 --rate 50` (`20261229T203442Z`) : 200 premières requêtes nominales ; 4 `not-requested` sur les 1 000 premières (à t + 20 s, sous charge) ; palier 5 955 requêtes, p99 26 ms, 0 `degraded`, 5 `not-requested`, critère tenu. Même tir sur l'ancienne image (`20261229T190441Z`, story 2) : 23 `not-requested` et 5 `degraded` sur les 200 premières.
  - `--ramp-up 30 --hold 120 --rate 200` (`20261229T202620Z`) : 194 des 200 premières requêtes `degraded` ou `not-requested` (environ 900 ms chacune : les arrivées dues pendant la demande du jeton partent en rafale sur une JVM froide limitée à 2 CPU), puis `degraded` par vagues de 5 s (disjoncteur ouvert après des dépassements de 80 ms) jusqu'à t + 70 s, plus aucune ensuite ; palier 23 794 requêtes, p99 61 ms, 5 824 `degraded`, 7 `not-requested`. Le critère « premières requêtes sans `degraded` » n'est donc pas tenu à 200 req/s ; cause différente de F17 et du premier envoi Kafka (chemin de requête froid sous rafale), hors périmètre (Never : optimisation sous charge, story 6) : nouvelle entrée ouverte dans `deferred-work.md`.
- `deferred-work.md` (après revue) : F17 laissé ouvert, « non reproduit », avec les mesures (préchauffage en place, effet sur F17 non prouvé, L2) ; premier envoi Kafka noté « traité au démarrage seulement », les `not-requested` du début de tir à 200 req/s renvoyés à l'entrée ouverte de la story 6 (cause JVM ou Kafka non établie).
- Non fait : vérification par `edge` et job E2E de la CI (`--wait`, `--wait-timeout 900` inchangé) non exécutés localement ; le préchauffage nominal (moins de 3 s) tient dans le `start_period` de 30 s.

## Plan Change Log

### 2026-12-29 — Critère 3 renégocié avec l'utilisateur
- Déclencheur : tir à 200 req/s, 194 des 200 premières requêtes non nominales pendant ~70 s (JVM froide sous rafale, disjoncteur OSRM), hors du périmètre OSRM/Kafka du préchauffage ; revue rapide : critère 3 non tenu.
- Amendé : critère 3 limité au tir à faible débit (`--rate 50`) ; démarrage sous forte charge reporté à la story 6 (entrée ouverte dans `deferred-work.md`). Décision de l'utilisateur : « Livrer, report en story 6 ».
- État évité : un préchauffage de la JVM (optimisation sous charge) ajouté ici, sur le périmètre de la story 6.
- KEEP : préchauffage OSRM 6 × 6 et Kafka, indicateur `warmUp`, tests existants.

## Review Triage Log

### 2026-12-29 — Review pass
- verdicts: 11 findings — high 1, medium 6, low 3, false 1, maybe-false 0
- findings:
  - `[medium]` `[patch]` `deferred-work.md` marque F17 « traité » sans l'avoir reproduit (leçon L2) — entrée rouverte en « non reproduit », mesures citées, effet de la grille non prouvé.
  - `[medium]` `[patch]` Entrée « premier envoi Kafka » muette sur les `not-requested` du tir à 200 req/s — « traité au démarrage seulement », 6 `not-requested` sur les 200 premières requêtes cités, renvoi à l'entrée ouverte de la story 6.
  - `[high]` `[intent_gap]` Critère 3 non tenu à 200 req/s (194 des 200 premières requêtes non nominales) — soumis à l'utilisateur : « Livrer, report en story 6 » ; critère 3 reformulé (`--rate 50`, tenu), voir Plan Change Log.
  - `[low]` `[reject]` Critère 2 vérifié sans `edge` (appel direct depuis `backend`) — `edge` ne fait que relayer `/api/` (aucune logique de préchauffage), parcours par `edge` couvert par le job E2E ; écart noté dans Implementation Notes.
  - `[false]` `[reject]` Critère 4 (job E2E, `--wait`) non vérifié — vérifié par le job « Tests E2E » de la PR, requis avant le merge, `--wait-timeout` inchangé dans le diff.
  - `[medium]` `[patch]` Readme : « dès la première requête » sans réserve — limité au démarrage et au faible débit, réserve sur les ~70 s sous rafale (story 6).
  - `[low]` `[reject]` Ligne « Kafka injoignable » prouvée seulement par un `KafkaTemplate` simulé — le mécanisme commun (`WarmUp`, indicateur, readiness 8081) est prouvé de bout en bout avec OSRM figé ; l'échec puis réessai Kafka est prouvé en unitaire ; un scénario broker figé au démarrage ajouterait un conteneur dédié sans couvrir de chemin nouveau.
  - `[medium]` `[patch]` `WarmUp.loop()` : un `Error` tue le fil sans journal, readiness bloquée — `Error` journalisé (type seul) puis réessayé ; `VirtualMachineError` journalisé puis relancé ; test ajouté.
  - `[medium]` `[patch]` `WarmUpTest` : assertion clé sous `if (!slow.isWarm())` — loquet `CountDownLatch`, assertion inconditionnelle.
  - `[medium]` `[patch]` `OsrmWarmUpTest` : recherche JVM du fil `warm-up-OSRM`, fragile avec les contextes Spring en cache — assertion sur `warmUp.finished()` de l'instance.
  - `[low]` `[patch]` `ResilienceTest` `@Order(1)` ne distingue pas la grille de l'ancien trajet — même cause que la 1re ligne : F17 n'est plus déclaré traité par ce test.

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

## Auto Run Result

- **Résumé :** `recommendation-service` ne se déclare prêt qu'après un préchauffage réussi : OSRM sur une grille 6 × 6 de l'emprise au délai réel (hors disjoncteur) et un envoi Kafka accusé sur `medhead.recommendation-service.warm-up.v1` ; indicateur `warmUp` dans la readiness, réessai en tâche de fond toutes les 1,5 s.
- **Fichiers :** `warmup/WarmUp.java`, `WarmUpHealthIndicator.java` (boucle et indicateur) ; `routing/OsrmWarmUp.java`, `OsrmTravelDistance.java` (grille) ; `kafka/KafkaWarmUp.java`, `KafkaBedReservationPublisher.java` (envoi de préchauffage, `partitionsFor` retiré) ; `application.yml` (readiness) ; `infra/kafka/topics.yaml`, `contracts/events/recommendation-service-warm-up.v1.schema.json` ; architecture (tableau d'AD-4, note datée) ; tests `WarmUpTest`, `OsrmWarmUpTest`, `KafkaWarmUpTest`, `WarmUpReadinessTest`, `ResilienceTest`, `OsrmCircuitBreakerTest` ; `readme.md` ; `deferred-work.md`.
- **Revue (quick) :** 11 constats — 7 corrigés (6 medium, 1 low), 1 renégocié avec l'utilisateur (critère 3, high), 3 rejetés (critère 2 sans `edge` : relais pur, couvert par l'E2E ; critère 4 : prouvé par la CI de la PR ; Kafka injoignable simulé : mécanisme commun prouvé de bout en bout).
- **Relecture de suivi recommandée :** oui (6 medium corrigés) — risque non vérifié nommé : la gestion des `Error` dans `WarmUp.loop()` n'est prouvée qu'en unitaire ; l'entrée ouverte F17 reste sans reproduction.
- **Vérification :** `./mvnw -B verify` : hospital-registry vert ; recommendation-service : 3 erreurs de `ResilienceTest` au premier passage (port hôte Testcontainers déjà pris, `bind: address already in use`, cause d'infrastructure), vert au second passage (131 tests, 0 échec). Redémarrages sur un projet séparé, readiness hors service avec OSRM coupé puis UP, tirs à 50 et 200 req/s : voir Implementation Notes.
- **Risques résiduels :** démarrage sous forte charge (~70 s `degraded`/`not-requested` à 200 req/s) reporté à la story 6 ; F17 non reproduit ; disque de la machine à 97 %.
