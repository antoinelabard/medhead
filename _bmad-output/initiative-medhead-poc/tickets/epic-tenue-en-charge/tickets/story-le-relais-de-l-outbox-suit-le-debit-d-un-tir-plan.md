---
title: "Le relais de l'outbox suit le débit d'un tir"
type: feature
ticket: '8'
created: '2026-12-31'
status: built
baseline_revision: '1a98389e44970dc9e73c394a28eb566c4e61a802'
route: full
route_source: auto
risk: medium
review: quick
review_source: pinned
lenses_ran: [quick]
review_loop_iteration: 0
followup_review_recommended: false
deferred:
  - summary: >-
      Critère « retombent à zéro dans la minute qui suit la fin du tir » à renégocier ou à tenir par le consommateur des demandes du registre.
    evidence: |-
      Tir 20270101T135049Z : outbox à 0 seulement 12 min 30 s après le tir, le consommateur des demandes (~400/s) écrivant encore ; le relais lui-même reste sous 285 lignes en attente.
    location: >-
      services/hospital-registry (consommateur des demandes de réservation)
    severity: medium
context:
  - '{project-root}/_bmad-output/initiative-medhead-poc/tickets/epic-tenue-en-charge/epic-tenue-en-charge.md'
  - '{project-root}/_bmad-output/initiative-medhead-plateforme/architecture-medhead-plateforme/architecture-medhead-plateforme.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Le relais de l'outbox de `hospital-registry` attend l'accusé de Kafka ligne par ligne (`send().get()`), par lots de 100 toutes les 200 ms : environ 120 lignes/s, contre environ 2 400 lignes/s produites à 800 req/s. Les lignes non relayées s'accumulent pendant tout le tir (R4), et la purge de la story 4 parcourt la table entière à chaque lot.

**Approach:** Le relais envoie un lot entier sans attendre chaque accusé, puis attend tous les accusés et marque relayé le préfixe accusé sans trou, dans l'ordre de séquence ; un lot plein enchaîne aussitôt sur le suivant. Une migration `V3` ajoute un index partiel sur les lignes relayées, que la requête de purge utilise.

**Décisions (2026-12-31) :**
- Un seul relais actif (verrou consultatif existant), ordre de séquence, marquage après l'accusé : inchangés (AD-6).
- Échec d'un envoi : la ligne et toutes celles qui la suivent dans le lot restent non relayées, même si certaines ont été accusées ; elles repartent au cycle suivant. Les doublons possibles sur Kafka gardent leur `id` CloudEvents (déjà dédoublonnés par `processed_event` côté registre et par la version côté copie locale).
- Taille de lot et délai d'attente des accusés : propriétés existantes (`batch-size`, `send-timeout`) exposées par variables `MEDHEAD_HOSPITAL_REGISTRY_OUTBOX_*` ; valeur par défaut du lot fixée par la mesure et consignée.
- Index : `CREATE INDEX … ON outbox (sequence) WHERE published_at IS NOT NULL` (forme ajustable si `EXPLAIN` le demande) ; requête de purge adaptée si nécessaire, sans jamais toucher une ligne non relayée.
- Tirs qui comptent : l'agent arrête la pile de démonstration (projet `medhead`) avant et la relance après, sans consulter l'utilisateur (renégocié par l'utilisateur le 2027-01-01).

## Boundaries & Constraints

**Always:**
- AD-6 : relais seul à publier, dans l'ordre de séquence, marquage seulement après accusé ; jamais d'envoi Kafka direct après un commit.
- Contrats inchangés : sujets, clés (`hospitalId`), en-têtes CloudEvents et contenus.
- L3 : `V1` et `V2` ne changent pas.
- Purge de la story 4 : fil dédié, rétention et intervalle par défaut inchangés.

**Never:**
- plusieurs relais en parallèle, ou un ordre par hôpital qui remplacerait l'ordre de séquence ;
- toucher `recommendation-service` (story 6), le producteur des autres services, ou `processed_event` ;
- relever `acks` ou couper l'idempotence du producteur pour gagner du débit.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Lot nominal | 1 000 lignes de plusieurs hôpitaux | envoyées dans l'ordre de séquence, toutes marquées après leurs accusés | — |
| Échec au milieu | la 3e ligne d'un lot échoue | lignes 1–2 marquées ; 3 et suivantes non marquées, renvoyées au cycle suivant dans l'ordre | avertissement sans contenu |
| Délai dépassé | accusés absents après `send-timeout` | aucune ligne non accusée marquée | réessai au cycle suivant |
| Lot plein | arriéré > taille de lot | lots enchaînés sans attendre l'intervalle | — |
| Verrou pris | autre relais actif | rien envoyé | — |
| Purge indexée | outbox de plusieurs centaines de milliers de lignes | sélection d'un lot par l'index partiel, sans parcours de toute la table | — |

</frozen-after-approval>

## Code Map

- `services/hospital-registry/src/main/java/com/medhead/registry/adapters/out/outbox/OutboxRelay.java` -- l.49-56 cycle `@Scheduled` (200 ms) dans une transaction ; l.64-70 `pg_try_advisory_xact_lock` ; l.71-78 sélection `WHERE published_at IS NULL ORDER BY sequence LIMIT`; l.80-94 envoi `send().get()` puis `UPDATE … WHERE sequence = :sequence`, `break` au premier échec ; l.98-110 en-têtes `ce_*` : à garder.
- `.../outbox/OutboxRelayProperties.java` -- `batchSize` 100, `sendTimeout` 5 s ; absents de `application.yml`.
- `.../outbox/OutboxPurge.java` -- l.92-101 sélection `published_at IS NOT NULL AND published_at < now() - … ORDER BY sequence LIMIT :batch`.
- `src/main/resources/application.yml` -- producteur l.12-22 (`acks: all`, idempotence, `max.in.flight` 5, `linger.ms`/`batch.size` par défaut) ; `outbox.*` l.65-72.
- `src/main/resources/db/migration/` -- `V1` (`outbox`, index `outbox_unpublished` sur `sequence WHERE published_at IS NULL`), `V2` ; convention `V<n>__snake_case.sql` avec commentaire d'en-tête `-- … (AD-x).`.
- `src/test/.../outbox/OutboxRelayTest.java` -- PostgreSQL Testcontainers, `KafkaTemplate` simulé (échec sur la clé "b") : modèle des nouveaux tests ; `OutboxPurgeTest.java` -- modèle pour le test d'index.
- `.../adapters/out/persistence/OutboxWriter.java` -- clé `hospitalId`, sujets : inchangé.
- `compose.yaml` -- `hospital-registry` (profils `app`, `load`) : variables du relais si exposées.

## Tasks & Acceptance

**Execution:**
- [x] `OutboxRelay.java` -- envoi du lot sans attente unitaire, attente groupée bornée par `send-timeout`, marquage du préfixe accusé en une instruction, enchaînement tant que le lot est plein -- débit (R4) sous AD-6.
- [x] `OutboxRelayProperties.java`, `application.yml`, `compose.yaml` -- `batch-size` et `send-timeout` exposés ; défaut du lot fixé par la mesure.
- [x] `V3__outbox_published_index.sql` -- index partiel des lignes relayées ; `OutboxPurge.java` ajusté seulement si `EXPLAIN` ne choisit pas l'index.
- [x] `OutboxRelayTest.java` -- chaque ligne de la matrice : ordre sur plusieurs hôpitaux, préfixe accusé sur échec au milieu, délai dépassé, enchaînement des lots, verrou.
- [x] `OutboxPurgeTest.java` -- outbox volumineuse : `EXPLAIN` de la sélection passe par l'index, aucune ligne non relayée purgée.
- [x] `readme.md` -- paragraphe « Publication fiable par outbox » : envoi par lots, variables.
- [x] `_bmad-output/initiative-medhead-poc/deferred-work.md` -- entrées « débit du relais » et « coût de la purge » : résolution avec les mesures de la Verification (leçon L2).

**Acceptance Criteria:**
- Given un tir par défaut, démo arrêtée, when le palier tourne, then les lignes non relayées restent bornées (échantillon toutes les 15 s) et retombent à zéro dans la minute qui suit la dernière écriture dans l'outbox (critère reformulé par l'utilisateur le 2027-01-01).
- Given la suite de `hospital-registry`, then les tests existants gardent leur résultat et les nouveaux sont verts.

## Implementation Notes

- `OutboxRelay` : `send()` de tout le lot (arrêt au premier envoi refusé de façon synchrone par le producteur), puis attente des accusés dans l'ordre sous une seule échéance `send-timeout` ; `UPDATE … WHERE sequence IN (:séquences accusées)` par liste explicite (et non par intervalle), pour ne jamais marquer une ligne de séquence inférieure validée après la sélection. Chaque lot a sa transaction et reprend le verrou consultatif. Enchaînement des lots pleins borné à 2 s par cycle (`CHAIN_BUDGET`, voir Plan Change Log). Avertissement : séquence, nombre de lignes renvoyées, exception, jamais le contenu.
- `OutboxRelayProperties` : `batch-size` de 1 à 10 000 (liste de paramètres du marquage), `send-timeout` strictement positif ; variables `MEDHEAD_HOSPITAL_REGISTRY_OUTBOX_BATCH_SIZE` et `…_SEND_TIMEOUT` dans `application.yml` et `compose.yaml`.
- Test existant `OutboxRelayTest` « arrêt au premier échec » réécrit : un échec asynchrone n'arrête plus les envois suivants du lot (décision du 2026-12-31) ; le résultat attendu (b et c non relayées, puis renvoyées dans l'ordre) est gardé.
- Mesures (2027-01-01, machine de développement, démo arrêtée pendant les mesures puis relancée) :
  - Avant (image `load` du 2026-12-30, code de la baseline) : vidage des 4 006 lignes des jeux `scenario` + `load-2000` au démarrage en 35,0 s, soit 114 lignes/s. Après : 3 474 lignes relayées dans les 15 premières secondes, vidage limité par l'import.
  - Tir par défaut `tests/load/run.sh --keep` (120 s + 300 s à 800 req/s, `tests/load/results/20270101T135049Z`), outbox échantillonnée toutes les 15 s (90 échantillons) : au palier, 3 à 129 lignes non relayées, environ 11 500 relayées par 15 s ; après le tir, le consommateur des demandes du registre rattrape son retard (151 339 demandes 2 min 30 s après la fin) et l'outbox reçoit jusqu'à 19 038 lignes par 15 s (1 270 lignes/s) avec au plus 285 non relayées ; 0 dans les 15 s qui suivent la dernière écriture (14:10:40 UTC), 12 min 30 s après la fin du tir à cause de ce consommateur. Délai d'écriture à relais : p99 0,21 s, maximum 11 s (une attente d'accusé dépassée lors d'un REQUEST_TIMED_OUT de Kafka, lot renvoyé au cycle suivant comme prévu). Tir lui-même : 799,9 req/s, p99 136 ms, 0 % d'erreurs, mais 207 162 `degraded` et 3,68 % de `not-requested` (goulot OSRM, story 6).
  - Sonde de débit maximal (100 000 copies de lignes de capacité, même version, ignorées des consommateurs) après le tir, registre relancé à chaque taille : lot 100 : 6 363 lignes/s ; 250 : 10 026 ; 500 : 11 465 ; 1 000 : 16 934, puis 3 159 (JVM froide juste après la relance), 19 269 et 14 609 ; 2 000 : 10 133 ; 5 000 : 15 580. Mesures bruitées d'un facteur 2 ; au-delà de 250, toutes dépassent de loin les ~2 400 lignes/s d'un tir à 800 req/s tout nominal. Défaut retenu : 1 000 (meilleur groupe de mesures, transactions et listes de marquage modérées).
  - `EXPLAIN` : avec l'index prévu `(sequence) WHERE published_at IS NOT NULL`, PostgreSQL gardait Seq Scan + Sort sur 300 000 lignes dès que le lot approchait le nombre de lignes expirées (test), et la fin de passage parcourait toutes les lignes relayées (63 ms sur 480 000 lignes en essai) ; forme retenue `(published_at, sequence) WHERE published_at IS NOT NULL` avec `ORDER BY published_at, sequence`. Sur l'outbox du tir (423 910 lignes, 181 Mo, index 13 Mo) : Index Only Scan `outbox_published`, lot plein de 10 000 en 2,1 ms, sélection vide (rétention 1 h) en 0,05 ms ; l'ancien ordre `ORDER BY sequence` passait par la clé primaire avec filtre en 4,1 ms. Dans `OutboxPurgeTest` (300 000 lignes, lot ≥ lignes expirées) : Bitmap Index Scan sur `outbox_published` puis tri des seules lignes expirées.
- Vérification : `./mvnw -B -pl services/hospital-registry verify` vert, 70 tests (9 dans `OutboxRelayTest`, 8 dans `OutboxPurgeTest`). `gh pr checks` non lancé : pas de PR à ce stade (commit et push hors du périmètre de cet agent).

## Plan Change Log

- 2027-01-01 — Index de purge : `(published_at, sequence)` au lieu de `(sequence)`, requête de purge triée par `published_at, sequence` (les plus anciennement relayées d'abord, ordre quasi identique à la séquence puisque le relais marque dans cet ordre) ; forme ajustable prévue par les décisions, justifiée par `EXPLAIN` (voir Implementation Notes).
- 2027-01-01 — Enchaînement des lots pleins limité à 2 s par cycle : le relais tourne sur le fil unique du planificateur de Spring, partagé avec le déclenchement des purges ; sans borne, un arriéré continu retarderait ces purges indéfiniment. Coût : au plus une pause de `poll-interval` (200 ms) toutes les 2 s sous arriéré.
- 2027-01-01 — AC « retombent à zéro dans la minute qui suit la fin du tir » : tenu pour l'outbox (0 dans les 15 s après la dernière écriture, jamais plus de 285 lignes en attente), mais le registre écrit encore des lignes 12 min 30 s après le tir, le temps que son consommateur des demandes rattrape son retard ; ce débit, hors du périmètre (consommateur et `processed_event`), est consigné dans `deferred-work.md` pour la story 6.

## Review Triage Log

### 2027-01-01 — Review pass
- verdicts: 5 findings — high 0, medium 1, low 3, false 1, maybe-false 0
- findings:
  - `[medium]` `[defer]` (tranché le 2027-01-01 : critère reformulé par l'utilisateur, débit du consommateur en nouvelle story) Critère « retombent à zéro dans la minute qui suit la fin du tir » non tenu tel qu'écrit : l'outbox n'atteint 0 que 12 min 30 s après le tir, parce que le consommateur des demandes du registre (~400/s) rattrape son retard et écrit encore ; la Plan Change Log le réinterprète (« 0 dans les 15 s après la dernière écriture ») sans renégociation humaine — réel ; le relais suit (≤ 285 lignes en attente), la cause est hors périmètre ; décision utilisateur requise avant merge (règle d'arrêt de la chaîne : critère à renégocier).
  - `[low]` `[patch]` `aPartialBatchEndsTheCycle` ne peut pas échouer (« d » inséré après le cycle) — corrigé : « d » est inséré pendant l'envoi de « c » et le test vérifie qu'il n'est pas envoyé dans ce cycle.
  - `[false]` `[reject]` Renvois accumulés dans le producteur après un délai dépassé jusqu'à remplir `buffer.memory` et bloquer 60 s — `application.yml` fixe `delivery.timeout.ms: 10000` et `max.block.ms: 5000` : les envois en attente expirent en 10 s, au plus deux copies d'un lot coexistent, et un blocage est borné à 5 s.
  - `[low]` `[patch]` Borne de durée du test de délai dépassé trop serrée pour la CI — corrigé : délai 500 ms, borne < 1 000 ms (une attente par ligne en prendrait au moins 1 000).
  - `[low]` `[patch]` Javadoc de `SELECT_BATCH` : « sans tri » contredit l'`EXPLAIN` du test (Bitmap Index Scan + tri des lignes expirées) — corrigé : ne revendique que l'index partiel, l'Index Only Scan sans tri observé sur l'outbox d'un tir, et un tri possible des seules lignes expirées.

## Auto Run Result

- **Résumé** : relais de l'outbox par lots (envoi sans attente unitaire, accusés attendus ensemble sous `send-timeout`, préfixe accusé marqué par liste de séquences, lots pleins enchaînés pendant au plus 2 s), un seul relais et ordre de séquence inchangés (AD-6) ; index partiel `outbox_published (published_at, sequence)` par `V3`, purge triée par `published_at, sequence`.
- **Fichiers** : `OutboxRelay.java` (lots asynchrones), `OutboxRelayProperties.java` (lot 1 000 par défaut, bornes), `application.yml` et `compose.yaml` (variables `…_OUTBOX_BATCH_SIZE`, `…_SEND_TIMEOUT`), `V3__outbox_published_index.sql` (index), `OutboxPurge.java` (requête `SELECT_BATCH`), `OutboxRelayTest.java` (9 tests, matrice entière), `OutboxPurgeTest.java` (`EXPLAIN` sur 300 000 lignes), `readme.md`, `deferred-work.md`.
- **Revue** : 3 correctifs (3 low), 1 report en décision utilisateur (critère de retour à zéro), 1 rejet (`false` : renvois bornés par `delivery.timeout.ms` 10 s et `max.block.ms` 5 s).
- **Revue de suivi recommandée** : non (aucun correctif high, aucun medium corrigé) ; correctifs : high 0, medium 0, low 3.
- **Vérification** : `./mvnw -B -pl services/hospital-registry verify` vert, 70 tests (premier passage en erreur sur un port Testcontainers déjà pris, infrastructure, relancé une fois) ; tir par défaut `20270101T135049Z` : 3 à 129 lignes non relayées au palier, au plus 285 au rattrapage, 0 dans les 15 s après la dernière écriture ; `EXPLAIN` : Index Only Scan sur l'outbox du tir.
- **Risques résiduels** : le consommateur des demandes de réservation du registre (~400/s) prend 12 min 30 s de retard à 800 req/s (consigné dans `deferred-work.md`) ; critère de retour à zéro à trancher par l'utilisateur.

## Design Notes

- Avec `enable.idempotence` et `max.in.flight ≤ 5`, Kafka garde l'ordre par partition ; marquer seulement le préfixe accusé sans trou garde l'ordre de séquence même si un envoi isolé échoue.
- Mesure de départ (story 4, tir à 200 req/s) : ~120 lignes/s, 64 654 en attente au pic, ~9 min de rattrapage, lot de purge à 9 ms sur ~64 000 lignes (Seq Scan + Sort).

## Verification

**Commands:**
- `./mvnw -B -pl services/hospital-registry verify` -- expected: vert, `OutboxRelayTest` et `OutboxPurgeTest` compris.
- `tests/load/run.sh --keep` (démo arrêtée par l'agent, relancée après), outbox échantillonnée toutes les 15 s par `docker compose -p medhead-load exec -T postgres psql -U medhead -d medhead -c "SELECT count(*) FILTER (WHERE published_at IS NULL) FROM outbox"` -- expected: borné au palier, 0 dans la minute après le tir ; puis `EXPLAIN` de la sélection de purge -- expected: index partiel ; puis `docker compose -p medhead-load --profile load --profile observability down -v`.
- `gh pr checks` -- expected: tous verts.
