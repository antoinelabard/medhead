---
title: "L'outbox du registre est purgée"
type: feature
ticket: '4'
created: '2026-12-23'
status: built
baseline_revision: '2f34e1fe59363a9d48e5fbbc3e77ecd298b2ea74'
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
- [x] `.../adapters/out/outbox/OutboxPurge.java` -- bean planifié (intervalle et délai initial lus des propriétés) ; lots suivant `sequence` jusqu'à un lot incomplet ; journalise le total ; avertit en cas d'échec -- F12, R4.
- [x] `.../adapters/out/outbox/OutboxPurgeProperties.java` -- `medhead.hospital-registry.outbox.purge` : `retention` (1h), `interval` (1m), `initialDelay` (1m), `batchSize` (10000).
- [x] `src/main/resources/application.yml` -- clés `purge.*` avec variables `MEDHEAD_HOSPITAL_REGISTRY_OUTBOX_PURGE_*`, convention de `poll-interval`.
- [x] `src/test/.../outbox/OutboxPurgeTest.java` -- chaque ligne de la matrice (dont un arriéré plus grand qu'un lot) ; une ligne publiée par `OutboxRelay` puis vieillie est purgée.
- [x] `compose.yaml` -- `MEDHEAD_HOSPITAL_REGISTRY_OUTBOX_PURGE_RETENTION: ${MEDHEAD_HOSPITAL_REGISTRY_OUTBOX_PURGE_RETENTION:-1h}`.
- [x] `readme.md` -- paragraphe « Publication fiable par outbox » : une phrase sur la purge, la rétention et la variable.

**Acceptance Criteria:**
- Given des lignes relayées expirées et des lignes non relayées ou récentes, when la purge passe, then seules les premières disparaissent, test d'intégration vert en CI.
- Given `tests/load/run.sh --keep` lancé avec une rétention courte, when le tir s'achève et que rétention plus intervalle se sont écoulés, then `outbox` ne contient plus que des lignes non relayées ou récentes, et leur nombre ne croît plus.
- Given la suite de `hospital-registry` avec les valeurs par défaut, then aucun test existant ne change de résultat (`HospitalPublicationTest` compris).

## Implementation Notes

- **Code :** `OutboxPurge` (paquet `adapters.out.outbox`) et `OutboxPurgeProperties` comme prévu. La rétention passe en paramètre SQL `make_interval(secs => …)`, comparée au `now()` de la base (celui qui a posé `published_at`) : aucune dépendance à l'horloge de l'application. Chaque lot est une instruction hors transaction englobante (validée seule) ; la boucle s'arrête au premier lot incomplet. `interval` et `initial-delay` sont lus par `@Scheduled` via les clés de `application.yml` (convention de `poll-interval`) ; le record les garde pour documenter leurs valeurs par défaut. En cas d'échec, l'avertissement indique combien de lignes ont déjà été purgées pendant ce passage.
- **application.yml :** les 4 clés `purge.*` sont exposées (`MEDHEAD_HOSPITAL_REGISTRY_OUTBOX_PURGE_RETENTION`, `_INTERVAL`, `_INITIAL_DELAY`, `_BATCH_SIZE`) ; seule la rétention est relayée par `compose.yaml`.
- **Tests :** `OutboxPurgeTest` (5 tests, PostgreSQL Testcontainers, beans construits à la main) couvre chaque ligne de la matrice : expirée supprimée, récente et non relayée conservées (dont une non relayée vieille d'un an) ; arriéré de 7 lignes avec des lots de 3 (un lot unique supprime exactement les 3 premières en séquence, un passage supprime les 7) ; base injoignable (port 1) : aucune exception, rien supprimé, la purge suivante sur la bonne base réussit ; une ligne publiée par `OutboxRelay` est conservée tant qu'elle est récente, puis purgée une fois vieillie. `./mvnw -B -pl services/hospital-registry verify` : BUILD SUCCESS, 61 tests, 0 échec (`HospitalPublicationTest` 4/4, `ArchitectureTest` 3/3 inchangés).
- **Tir de vérification (2026-12-29)**, `MEDHEAD_HOSPITAL_REGISTRY_OUTBOX_PURGE_RETENTION=1m tests/load/run.sh --ramp-up 30 --hold 120 --rate 200 --keep` (rapport `tests/load/results/20261229T211432Z`, non versionné) : 200,0 req/s sur le palier, p95 30 ms, p99 68 ms, 0 % d'erreurs ; 3 101 `degraded` et 58 `not-requested` (0,24 %), donc critère du tir non tenu — c'est le constat connu de la story 3 (JVM froide sous rafale), reporté en story 6, sans lien avec la purge.
  - Purges journalisées (un passage par minute après le délai initial) : 21:14:13 → 4 006 lignes (import des jeux) ; 21:15 → rien d'expiré, aucun journal ; 21:16:13 → 3 598 ; 21:17:14 → 6 700 ; 21:18:14 → 7 000 ; 21:19:14 → 7 200 ; 21:20:14 → 7 100.
  - Outbox échantillonnée toutes les 15 s : total maximal 77 354 lignes à la fin du tir (21:17:06), puis décroissant à chaque purge : 70 702 → 63 702 → 56 502 → 49 402 (21:20:23). Juste après une purge, `expired` (publiées il y a plus de 1 min) tombe à 800–1 000 puis remonte jusqu'à ~6 200 avant la purge suivante : 0 « à un intervalle près », comme attendu. Requête de la Verification à 21:20:32 : `pending` 40 002, `expired` 2 100, total 49 402. La table occupait 31 Mo pour ~64 k lignes.
  - Coût : `EXPLAIN ANALYZE` de la sous-requête de sélection sur ~64 k lignes : **9 ms**. Surprise : le planificateur choisit un parcours séquentiel suivi d'un tri, pas un parcours de la clé primaire qui « s'arrête tôt » (Design Notes) : les lignes non relayées, majoritaires, sont en fin de séquence mais le filtre sur `published_at` n'est pas indexé. Coût linéaire dans la taille de la table : négligeable ici, à remesurer si l'outbox atteint des millions de lignes (800 req/s sans rattrapage du relais). Un index partiel sur `published_at WHERE published_at IS NOT NULL` serait la piste, avec une migration `V3` — hors périmètre (décision « aucun index nouveau »).
- **Corrections après revue :** le `@Scheduled` de la purge ne fait plus que confier le passage à un exécuteur mono-fil propre à `OutboxPurge` (fil virtuel `outbox-purge`, arrêté à la destruction du bean) : le planificateur par défaut de Boot, partagé avec le relais (un seul fil pour les tâches à délai fixe), n'est jamais occupé par un passage ; un cycle qui trouve le passage précédent en cours est sauté. Aucun bean `TaskScheduler` ajouté. `batchSize` non positif refusé au démarrage (constructeur du record ; `LIMIT 0` bouclait sans fin). Les placeholders `@Scheduled` portent `:1m`, comme le record. Le test « base indisponible » vérifie l'avertissement journalisé ; deux tests ajoutés (cycle planifié non bloquant sans passage concurrent, taille de lot nulle refusée) : `OutboxPurgeTest` 7/7.
- Les deux constats ci-dessous (débit du relais, parcours séquentiel de la purge) sont reportés pour la story 6 dans `_bmad-output/initiative-medhead-poc/deferred-work.md`.
- **Constat pour la story 6 (non traité ici, « Never : toucher le débit du relais ») :** le relais plafonne à ~115–120 lignes/s (lot de 100, envoi synchrone ligne par ligne, attente de l'accusé `acks=all`), alors que 200 req/s en produisent ~600/s. Pendant le tir, les lignes non relayées ont atteint 64 654 et il fallait ~9 min après la fin du tir pour les relayer (40 002 encore en attente 3 min après). À 800 req/s, le retard des événements de capacité et de confirmation grandirait de ~2 300 lignes/s. La purge borne les lignes relayées ; seul le débit du relais bornera les non relayées.

## Plan Change Log

## Review Triage Log

### 2026-12-29 — Review pass
- verdicts: 7 findings — high 1, medium 1, low 2, false 2, maybe-false 0 (1 rejeté : correction du plan)
- findings:
  - `[high]` `[patch]` La purge, tâche `@Scheduled` à délai fixe, partage le fil unique du planificateur (`SimpleAsyncTaskScheduler` avec les fils virtuels) avec `OutboxRelay` : une longue passe (parcours et tri de la table à chaque lot) bloque le relais — passe confiée à un exécuteur privé à un fil virtuel `outbox-purge`, cycle sauté si la passe précédente tourne, arrêt à la destruction du bean ; test : `purge()` rend la main pendant une passe bloquée, aucune seconde passe concurrente.
  - `[medium]` `[patch]` `batch-size` à 0 : boucle sans fin (`LIMIT 0`, 0 == 0) — taille non positive refusée au démarrage (constructeur compact), test ajouté.
  - `[low]` `[patch]` `interval` et `initialDelay` du record jamais lus, `@Scheduled` sans valeur par défaut — valeurs par défaut `:1m` dans les deux gabarits.
  - `[false]` `[reject]` Critère 2 seulement en partie montré (`expired` 2 100, observation courte, tir à 200 req/s) — rétention = intervalle = 1 min : `expired` reste sous un intervalle de production (~6 200 lignes au pic avant chaque purge, ~800 à 1 000 juste après), le total décroît à chaque purge (70 702 → 49 402) ; le débit du tir ne change que le volume.
  - `[false]` `[reject]` Critère 1 « vert en CI » non prouvé — prouvé par « Tests Java » sur la PR, requis avant le merge.
  - `[low]` `[patch]` Ligne « Base indisponible » : l'avertissement n'est pas vérifié — `OutputCaptureExtension`, assertion sur `WARN` et `Outbox purge failed`.
  - `[low]` `[reject]` Design Notes contredites par la mesure (parcours séquentiel et tri, pas d'arrêt précoce) — correction du plan, hors triage ; mesure consignée dans Implementation Notes et entrée ouverte pour la story 6 dans `deferred-work.md`.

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

## Auto Run Result

- **Résumé :** `OutboxPurge` supprime par lots de 10 000, dans l'ordre de `sequence`, les lignes d'outbox relayées depuis plus que la rétention (1 h par défaut, `MEDHEAD_HOSPITAL_REGISTRY_OUTBOX_PURGE_RETENTION`), toutes les minutes, sur son propre fil ; une ligne non relayée n'est jamais touchée.
- **Fichiers :** `OutboxPurge.java` (purge planifiée, exécuteur dédié) ; `OutboxPurgeProperties.java` (propriétés, taille de lot positive) ; `application.yml` (clés `purge.*`) ; `OutboxPurgeTest.java` (matrice, arriéré, base indisponible, passe non bloquante) ; `compose.yaml` (rétention) ; `readme.md` ; `deferred-work.md` (débit du relais, coût de la requête).
- **Revue (quick) :** 7 constats — 4 corrigés (1 high, 1 medium, 2 low), 3 rejetés (critère 2 tenu à un intervalle près ; critère 1 prouvé par la CI de la PR ; Design Notes : correction du plan).
- **Relecture de suivi recommandée :** oui (un high corrigé) — risque non vérifié nommé : la passe sur exécuteur dédié n'a pas été rejouée sous charge (tir de vérification fait avant la correction).
- **Vérification :** `./mvnw -B -pl services/hospital-registry verify` vert (63 tests) ; tir `--rate 200` avec rétention 1 min (`20261229T211432Z`) : purges de 3 600 à 7 200 lignes par minute, total de l'outbox en baisse à chaque purge après le tir, lot à 9 ms sur ~64 000 lignes.
- **Risques résiduels :** relais à ~120 lignes/s contre ~600 produites à 200 req/s (story 6) ; requête de purge en parcours séquentiel, coût croissant avec la table (story 6).
