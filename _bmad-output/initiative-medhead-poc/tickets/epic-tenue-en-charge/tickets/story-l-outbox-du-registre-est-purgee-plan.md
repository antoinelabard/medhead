---
title: "L'outbox du registre est purgée"
type: feature
ticket: '4'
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

**Problem:** le relais de l'outbox de `hospital-registry` marque les lignes publiées (`published_at`) sans jamais les supprimer (F12). Au palier de 800 req/s, chaque demande écrit deux à trois lignes : l'outbox grossit sans fin pendant et après un tir (epic R4).

**Approach:** une purge planifiée, sur le modèle de `ProcessedEventPurge`, supprime par lots les lignes publiées depuis plus longtemps qu'une rétention configurable. Une ligne non publiée n'est jamais touchée, quel que soit son âge.

**Décisions (2026-12-23) :**
- Rétention par défaut 1 h ; purge toutes les minutes, délai initial 1 min ; lots de 10 000.
- Aucun index nouveau, donc aucune migration `V3` : parcours par `sequence`, coût mesuré lors du tir de vérification.
- La rétention passe par une variable de `compose.yaml`, raccourcie pour la vérification après un tir.

## Boundaries & Constraints

**Always:**
- AD-6 : le relais reste seul à publier, dans l'ordre de séquence ; la purge ne lit ni ne modifie `published_at IS NULL` et ne prend pas le verrou du relais.
- Condition de suppression : `published_at IS NOT NULL` et plus ancien que la rétention.
- Purge en échec : avertissement et réessai au cycle suivant, sans arrêter le service.
- L3 : les migrations appliquées (`V1`, `V2`) ne changent pas.

**Never:**
- supprimer dans le relais lui-même ; toucher `processed_event` ou `ProcessedEventPurge` ;
- toucher le débit du relais (taille de lot, intervalle) : story 6, si les mesures le demandent ;
- reprendre le scope des stories 1 à 3 et 5.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Relayée et expirée | `published_at` plus ancien que la rétention | supprimée | — |
| Relayée récente | `published_at` plus récent que la rétention | conservée | — |
| Non relayée ancienne | `published_at IS NULL`, `created_at` très ancien | conservée | — |
| Gros arriéré | plus de lignes expirées qu'un lot | supprimées en plusieurs lots au même passage, transactions courtes | — |
| Base indisponible | erreur JDBC | rien supprimé | avertissement, réessai au cycle suivant |

</frozen-after-approval>

## Code Map

- `services/hospital-registry/src/main/resources/db/migration/V1__hospitals_and_outbox.sql` -- `outbox` (`sequence` bigserial PK, `published_at` nullable), index partiel `outbox_unpublished`.
- `.../registry/adapters/out/outbox/OutboxRelay.java` -- `UPDATE … SET published_at = now()`, jamais de `DELETE` (F12 ouvert).
- `.../adapters/out/outbox/OutboxRelayProperties.java` -- préfixe `medhead.hospital-registry.outbox`, modèle de propriétés.
- `.../adapters/out/persistence/ProcessedEventPurge.java` -- modèle : `@Scheduled`, avertissement en cas d'échec.
- `src/test/.../outbox/OutboxRelayTest.java` -- modèle de test (PostgreSQL Testcontainers, Flyway, bean construit à la main).
- `src/test/.../adapters/HospitalPublicationTest.java` -- compte les lignes d'outbox : la rétention par défaut ne doit pas purger pendant la suite.
- `src/test/.../ArchitectureTest.java` -- la purge reste dans `adapters.out.outbox`.
- `compose.yaml` -- `hospital-registry` en `profiles: [app, load]` depuis la story 1.

## Tasks & Acceptance

**Execution:**
- [ ] `.../adapters/out/outbox/OutboxPurge.java` -- bean planifié (intervalle et délai initial lus des propriétés) ; lots suivant `sequence` jusqu'à un lot incomplet ; journalise le total ; avertit en cas d'échec -- F12, R4.
- [ ] `.../adapters/out/outbox/OutboxPurgeProperties.java` -- `medhead.hospital-registry.outbox.purge` : `retention` (1h), `interval` (1m), `initialDelay` (1m), `batchSize` (10000).
- [ ] `src/main/resources/application.yml` -- clés `purge.*` avec variables `MEDHEAD_HOSPITAL_REGISTRY_OUTBOX_PURGE_*`, convention de `poll-interval`.
- [ ] `src/test/.../outbox/OutboxPurgeTest.java` -- chaque ligne de la matrice (dont un arriéré plus grand qu'un lot) ; une ligne publiée par `OutboxRelay` puis vieillie est purgée.
- [ ] `compose.yaml` -- `MEDHEAD_HOSPITAL_REGISTRY_OUTBOX_PURGE_RETENTION: ${MEDHEAD_HOSPITAL_REGISTRY_OUTBOX_PURGE_RETENTION:-1h}`.
- [ ] `readme.md` -- paragraphe « Publication fiable par outbox » : une phrase sur la purge, la rétention et la variable.

**Acceptance Criteria:**
- Given des lignes relayées expirées et des lignes non relayées ou récentes, when la purge passe, then seules les premières disparaissent, test d'intégration vert en CI.
- Given `tests/load/run.sh --keep` lancé avec une rétention courte, when le tir s'achève et que rétention plus intervalle se sont écoulés, then `outbox` ne contient plus que des lignes non relayées ou récentes, et leur nombre ne croît plus.
- Given la suite de `hospital-registry` avec les valeurs par défaut, then aucun test existant ne change de résultat (`HospitalPublicationTest` compris).

## Implementation Notes

## Plan Change Log

## Review Triage Log

## Design Notes

Suivre `sequence` : les lignes anciennes sont en tête de clé primaire, `ORDER BY sequence LIMIT :batch` s'arrête tôt sans index. La condition sur `published_at` reste : la purge ne suppose jamais que les lignes publiées forment un préfixe.

```sql
DELETE FROM outbox WHERE sequence IN (
  SELECT sequence FROM outbox
  WHERE published_at IS NOT NULL AND published_at < now() - :retention
  ORDER BY sequence LIMIT :batch)
```

Ordre de grandeur : 800 req/s × 3 lignes ≈ 2 400 lignes/s, près de 9 millions par heure ; rétention et intervalle bornent la taille de l'outbox pendant un tir.

## Verification

**Commands:**
- `./mvnw -B -pl services/hospital-registry verify` -- expected: BUILD SUCCESS, `OutboxPurgeTest` et `ArchitectureTest` verts.
- `MEDHEAD_HOSPITAL_REGISTRY_OUTBOX_PURGE_RETENTION=1m tests/load/run.sh --keep`, puis après une minute de plus : `docker compose -p medhead-load exec postgres psql -U medhead -d medhead -c "SELECT count(*) FILTER (WHERE published_at IS NULL) AS pending, count(*) FILTER (WHERE published_at < now() - interval '1 minute') AS expired FROM outbox"` -- expected: `expired` vaut 0 (à un intervalle près). Ensuite `docker compose -p medhead-load down -v`.
- `gh pr checks` -- expected: tous verts.
