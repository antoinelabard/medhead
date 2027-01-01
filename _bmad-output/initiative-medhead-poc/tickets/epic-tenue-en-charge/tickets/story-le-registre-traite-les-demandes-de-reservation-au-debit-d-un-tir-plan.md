---
title: "Le registre traite les demandes de réservation au débit d'un tir"
type: feature
ticket: '10'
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

**Problem:** Le consommateur des demandes de réservation de `hospital-registry` traite ~400 demandes/s pour ~800 produites à 800 req/s : un seul fil pour 6 partitions, une transaction d'environ sept allers-retours et un commit d'offset par demande. Au tir de la story 8, 151 339 demandes de retard 2 min 30 s après la fin, outbox alimentée 12 min 30 s après.

**Approach:** Paralléliser la consommation par partition (jusqu'à 6 consommateurs, l'ordre par hôpital étant celui de la partition) et réduire le coût par demande là où la mesure le désigne (commit d'offset, écritures de l'outbox), en gardant une transaction par demande avec `processed_event` et le verrouillage optimiste.

**Décisions (2027-01-01) :**
- Parallélisme du listener ≤ 6 (nombre de partitions) ; pool de connexions dimensionné en conséquence ; réglages par variables `MEDHEAD_HOSPITAL_REGISTRY_*`, défauts fixés par la mesure.
- Une demande = une transaction (décision, `processed_event`, outbox) : inchangé. Regrouper plusieurs demandes dans une transaction est hors périmètre.
- Commit d'offset : mode du conteneur libre (`record` ou par lot) tant qu'un enregistrement n'est jamais committé avant sa transaction.
- Écritures de l'outbox d'une même décision : regroupables en une instruction si la mesure le justifie, ordre de séquence gardé.
- Tirs : l'agent arrête la démo avant et la relance après.

## Boundaries & Constraints

**Always:**
- AD-4 (clé `hospitalId`, idempotence par `id` CloudEvents), AD-5 (décrément sur le primaire sous verrouillage optimiste, `processed_event` dans la même transaction), AD-6 (relais de la story 8 seul publicateur).
- Topic, contrats, 6 partitions, groupe `hospital-registry` : inchangés.
- Gestionnaire d'erreurs actuel (F14) inchangé.

**Never:**
- toucher `recommendation-service` ou le relais de l'outbox ;
- commit d'offset avant la transaction de la demande ;
- plus de consommateurs que de partitions, ou un nouveau topic.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Parallèle, hôpitaux distincts | demandes sur 6 partitions | décidées en parallèle, toutes confirmées ou rejetées | — |
| Même hôpital | N demandes, M < N lits | exactement M confirmations, lits à 0, jamais négatifs | conflit optimiste réessayé |
| Ordre par hôpital | demandes a, b, c d'un hôpital | décidées dans l'ordre a, b, c | — |
| Doublon | même `id` rejoué après rééquilibrage | une seule décision | `processed_event` |
| Échec de transaction | base indisponible pour une demande | offset non committé, demande retraitée | gestionnaire actuel |

</frozen-after-approval>

## Code Map

- `services/hospital-registry/src/main/java/com/medhead/registry/adapters/in/kafka/BedReservationListener.java` l.46-48 -- `@KafkaListener(id="bed-reservations", …, autoStartup="false")`, listener par enregistrement, fabrique par défaut (un fil) ; journal INFO par décision l.61-64.
- `.../adapters/in/kafka/ReservationConsumerConfiguration.java` l.19 -- `DefaultErrorHandler(FixedBackOff(1000, UNLIMITED))` : garder (F14) ; lieu naturel d'une fabrique avec `concurrency`.
- `.../adapters/in/kafka/ReservationListenerStarter.java` l.26-30 -- démarrage sur `ApplicationReadyEvent`.
- `.../application/ProcessBedReservation.java` l.25-67 -- transaction, 5 essais sur conflit de version.
- `.../adapters/out/persistence/JdbcBedReservationStore.java` l.34-59 -- `processed_event` `ON CONFLICT DO NOTHING`, lecture, `UPDATE … WHERE capacity_version = ?`.
- `.../adapters/out/persistence/OutboxWriter.java` l.120-130 -- un `INSERT` par événement (3 par confirmation avec la remise des lits).
- `.../config/DataSourceConfiguration.java` -- sources écriture et lecture, Hikari par défaut (10).
- `src/main/resources/application.yml` l.9, 25-28, 62 -- fils virtuels, `auto-offset-reset`, `ack-mode: record`, groupe.
- `infra/kafka/topics.yaml` l.18-23 -- 6 partitions : inchangé.
- `compose.yaml` l.331-355 -- `hospital-registry` (variables à exposer).
- Tests : `src/test/.../adapters/BedReservationCycleTest.java` (Kafka + PostgreSQL, `concurrentRequestsNeverGoBelowZeroBeds` l.166 passe par le port, pas par le listener) ; `application/ProcessBedReservationTest.java`.

## Tasks & Acceptance

**Execution:**
- [ ] `ReservationConsumerConfiguration.java`, `application.yml`, `compose.yaml` -- parallélisme du listener et pool ; variables et défauts mesurés.
- [ ] Coût par demande (mode de commit, écritures de l'outbox) -- seulement si la mesure le désigne ; tir consigné avant et après.
- [ ] `BedReservationCycleTest.java` -- par le listener, parallélisme > 1 : chaque ligne de la matrice.
- [ ] `readme.md` -- réglages du consommateur ; `deferred-work.md` -- entrée « consommateur des demandes » résolue avec la mesure (L2).

**Acceptance Criteria:**
- Given un tir par défaut, démo arrêtée, when le palier tourne, then le retard du groupe `hospital-registry` reste borné (échantillon toutes les 15 s) et revient à zéro, avec les lignes non relayées de l'outbox, dans la minute qui suit la fin du tir.
- Given `./mvnw verify` et la CI, then tout est vert.

## Implementation Notes

## Plan Change Log

## Review Triage Log

## Design Notes

- Ordre par hôpital : une partition n'est lue que par un consommateur à la fois ; avec `concurrency` ≤ 6 et un listener par enregistrement, l'ordre d'une partition est gardé. Les fils virtuels ne changent pas ce modèle.
- Départ mesuré (story 8) : ~400 demandes/s, ~780 lignes d'outbox/s au rattrapage.

## Verification

**Commands:**
- `./mvnw -B -pl services/hospital-registry verify` -- expected: vert.
- `docker compose -p medhead stop`, puis `tests/load/run.sh --keep`, retard échantillonné toutes les 15 s par `docker compose -p medhead-load exec -T kafka /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server localhost:9092 --describe --group hospital-registry` et outbox par `psql` -- expected: borné au palier, 0 dans la minute après le tir ; puis `docker compose -p medhead-load --profile load --profile observability down -v` et `docker compose -p medhead start`.
- `gh pr checks` -- expected: tous verts.
