---
title: "Le relais de l'outbox suit le débit d'un tir"
type: feature
ticket: '8'
created: '2026-12-31'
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
- [ ] `OutboxRelay.java` -- envoi du lot sans attente unitaire, attente groupée bornée par `send-timeout`, marquage du préfixe accusé en une instruction, enchaînement tant que le lot est plein -- débit (R4) sous AD-6.
- [ ] `OutboxRelayProperties.java`, `application.yml`, `compose.yaml` -- `batch-size` et `send-timeout` exposés ; défaut du lot fixé par la mesure.
- [ ] `V3__outbox_published_index.sql` -- index partiel des lignes relayées ; `OutboxPurge.java` ajusté seulement si `EXPLAIN` ne choisit pas l'index.
- [ ] `OutboxRelayTest.java` -- chaque ligne de la matrice : ordre sur plusieurs hôpitaux, préfixe accusé sur échec au milieu, délai dépassé, enchaînement des lots, verrou.
- [ ] `OutboxPurgeTest.java` -- outbox volumineuse : `EXPLAIN` de la sélection passe par l'index, aucune ligne non relayée purgée.
- [ ] `readme.md` -- paragraphe « Publication fiable par outbox » : envoi par lots, variables.
- [ ] `_bmad-output/initiative-medhead-poc/deferred-work.md` -- entrées « débit du relais » et « coût de la purge » : résolution avec les mesures de la Verification (leçon L2).

**Acceptance Criteria:**
- Given un tir par défaut, démo arrêtée, when le palier tourne, then les lignes non relayées restent bornées (échantillon toutes les 15 s) et retombent à zéro dans la minute qui suit la fin du tir.
- Given la suite de `hospital-registry`, then les tests existants gardent leur résultat et les nouveaux sont verts.

## Implementation Notes

## Plan Change Log

## Review Triage Log

## Design Notes

- Avec `enable.idempotence` et `max.in.flight ≤ 5`, Kafka garde l'ordre par partition ; marquer seulement le préfixe accusé sans trou garde l'ordre de séquence même si un envoi isolé échoue.
- Mesure de départ (story 4, tir à 200 req/s) : ~120 lignes/s, 64 654 en attente au pic, ~9 min de rattrapage, lot de purge à 9 ms sur ~64 000 lignes (Seq Scan + Sort).

## Verification

**Commands:**
- `./mvnw -B -pl services/hospital-registry verify` -- expected: vert, `OutboxRelayTest` et `OutboxPurgeTest` compris.
- `tests/load/run.sh --keep` (démo arrêtée par l'agent, relancée après), outbox échantillonnée toutes les 15 s par `docker compose -p medhead-load exec -T postgres psql -U medhead -d medhead -c "SELECT count(*) FILTER (WHERE published_at IS NULL) FROM outbox"` -- expected: borné au palier, 0 dans la minute après le tir ; puis `EXPLAIN` de la sélection de purge -- expected: index partiel ; puis `docker compose -p medhead-load --profile load --profile observability down -v`.
- `gh pr checks` -- expected: tous verts.
