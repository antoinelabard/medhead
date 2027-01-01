---
title: "Le registre traite les demandes de réservation au débit d'un tir"
type: feature
ticket: '10'
created: '2027-01-01'
status: built
baseline_revision: '8019fd399fb3fb80415cd6e34cf9a62dd5c1ab36'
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
- [x] `ReservationConsumerConfiguration.java`, `application.yml`, `compose.yaml` -- parallélisme du listener et pool ; variables et défauts mesurés.
- [x] Coût par demande (mode de commit, écritures de l'outbox) -- seulement si la mesure le désigne ; tir consigné avant et après.
- [x] `BedReservationCycleTest.java` -- par le listener, parallélisme > 1 : chaque ligne de la matrice.
- [x] `readme.md` -- réglages du consommateur ; `deferred-work.md` -- entrée « consommateur des demandes » résolue avec la mesure (L2). (résolue avec la réserve du tir tmpfs, voir Implementation Notes)

**Acceptance Criteria:**
- Given un tir par défaut, démo arrêtée, when le palier tourne, then le retard du groupe `hospital-registry` reste borné (échantillon toutes les 15 s) et revient à zéro, avec les lignes non relayées de l'outbox, dans la minute qui suit la fin du tir.
- Given `./mvnw verify` et la CI, then tout est vert.

## Implementation Notes

- Parallélisme : `@KafkaListener(concurrency = "${medhead.hospital-registry.reservations.concurrency}")` sur `BedReservationListener` (fabrique de Spring Boot, gestionnaire d'erreurs F14 inchangé), réglage `MEDHEAD_HOSPITAL_REGISTRY_RESERVATIONS_CONCURRENCY` (défaut 6) validé de 1 à 6 par `ReservationConsumerProperties` (démarrage refusé au-delà du nombre de partitions). `ReservationConsumerConfiguration` n'a pas eu à changer. `ack-mode: record`, une transaction par demande, `processed_event` et verrouillage optimiste inchangés.
- Pool : la source d'écriture est un `HikariDataSource` lié à `medhead.hospital-registry.db.write.hikari` ; `maximum-pool-size` par `MEDHEAD_HOSPITAL_REGISTRY_DB_WRITE_POOL_SIZE`, défaut 10 (6 consommateurs, relais, deux purges, sonde de santé). Au tir « après », attente maximale d'une connexion relevée par `hikaricp.connections.acquire` : 25 ms sur un pool, 7 ms sur l'autre ; 10 suffit, défaut gardé. Les deux variables sont exposées dans `compose.yaml`.
- Coût par demande : non modifié, car la mesure désigne le disque et non le commit d'offset ni le nombre d'instructions de l'outbox. Pendant les blocages, `pg_stat_activity` montre les transactions du registre en `LWLock:WALWrite` (jusqu'à 7) derrière un `IO:WalSync` ; pression d'E/S (`/proc/pressure/io`) « full » jusqu'à 68 %, un `fsync` du WAL de plus de 20 s ; checkpoint PostgreSQL : `sync=10 s, longest=3,9 s`. WAL par demande : 18 Mo pour 5 104 demandes, soit environ 3,7 Ko (relais et purge compris), donc ~3 Mo/s à 800 req/s : c'est la latence des `fsync`, pas le volume, qui limite. Machine : SSD SATA de 120 Go (WD Green), système de fichiers plein à 95–99 % pendant les mesures, 4 CPU partagés. Un commit d'offset Kafka n'écrit rien de synchrone sur disque et regrouper les 3 `INSERT` de l'outbox ne réduit ni le nombre de `fsync` ni le WAL de façon notable : aucun des deux ne vise le goulot mesuré.
- Tir « avant » (code de la baseline, un consommateur, `tests/load/results/20270101T154553Z`, palier 15:47:57–15:52:57 UTC) : retard du groupe échantillonné toutes les 15 s : 10 (15:46:00), 18 240 (15:47:30), 54 005 (15:48:30), 91 471 (15:49:30), 126 931 (15:50:30), 162 099 (15:51:30), 198 293 (15:52:30), 210 558 à la fin du tir (15:53:00), 157 487 encore 5 min 45 s après (15:58:45, échantillonnage arrêté pour changer d'image) ; débit du consommateur ~200 à 230 demandes/s pendant le tir, ~300 à 360/s après ; outbox non relayée entre 3 et 228 lignes. Tir lui-même : 796,9 req/s, p99 2 010 ms, 233 686 `degraded`, 12,75 % de `not-requested`.
- Tir « après » (6 consommateurs, pool 10, `tests/load/results/20270101T161239Z`, palier 16:14:43–16:19:43 UTC) : **tir invalide** : l'instance mesurée s'est saturée (1 002 Mo sur 1 Go, 99 % de CPU, « Bed reservation request not acknowledged in time » × 12 877), palier incomplet (89 382 requêtes sur 240 000 attendues, 648,9 req/s, p99 10,6 s, 23,45 % d'erreurs, 27,15 % de `not-requested`) ; plus aucune demande produite après 16:17:15 (offset de fin figé à 122 081 sur ~288 000 au tir « avant »). Retard : 180 (16:13:15), 2 364 (16:13:45), 6 622 (16:14:15), 22 213 (16:14:45), 54 052 (16:16:30), 60 724 au plus (16:17:00), puis décroissant une fois la production arrêtée : 27 546 (16:18:00), 7 226 (16:19:00), 0 à 16:19:45 (2 s après la fin du palier), outbox non relayée à 0 au même échantillon (au plus 474 lignes pendant le tir). Blocages de 15 à 45 s sans aucun commit (16:14:30–16:15:15), en même temps que Kafka, PostgreSQL et l'instance mesurée.
- Rejeu sans tir (projet `medhead-load` gardé, offsets du groupe remis au début, `processed_event` vidée, 122 081 demandes) : 1 consommateur : 363 demandes/s en moyenne sur 138 s (420–445/s par 15 s hors blocage) ; 6 consommateurs : 324/s en moyenne, pointes à 971/s, blocages à 23–160/s ; 3 consommateurs : 286/s en moyenne, pointes à 670/s ; 1 consommateur rejoué en contrôle 10 min plus tard : ~250–270/s. Les moyennes dérivent dans le temps avec l'état du disque d'un facteur 1,5 : elles ne départagent pas 3 et 6. Défaut retenu : 6 (une partition par consommateur, meilleure pointe, plus de transactions par `fsync` groupé) ; le parallélisme double le débit hors blocage mais ne lève pas les blocages du disque.
- Tirs « après » 2 et 3 (2027-01-01, après libération du disque par l'utilisateur : 22 Go libres, 79 % ; images `load` reconstruites depuis l'arbre courant ; 6 consommateurs, pool 10 ; démo arrêtée avant, relancée après ; `medhead-load` supprimé par `down -v` après chaque tir ; retard, outbox et CPU/mémoire de l'instance mesurée échantillonnés toutes les 15 s). Un premier lancement du tir 2 s'est arrêté avant le tir (Grafana `unhealthy` dans les 120 s d'attente de `run.sh`, image Grafana tout juste retéléchargée ; port 3000 libre) ; relancé tel quel, il a démarré.
  - Tir 2 (`tests/load/results/20270101T173929Z`, palier 17:41:33–17:46:33 UTC) : palier complet (238 674 requêtes), 781,8 req/s servies, p95 6 065 ms, p99 6 312 ms, **39,42 % d'erreurs**, 138 693 `degraded`, 14,96 % de `not-requested`. Instance mesurée : 103 à 176 % de CPU, mémoire de 992 Mio dès 17:41:15 jusqu'à 1 024 Mio sur 1 Gio (17:44:15–17:46:00), production de demandes figée à 191 540 entre 17:44:30 et 17:46:00 ; 216 591 demandes produites en tout (288 000 envoyées par JMeter). Validité : palier complet mais tir non conforme (erreurs, `degraded`, instance à sa limite de mémoire). Retard : 317 (17:40:15), 4 839 (17:41:15), 23 722 (17:41:45), 42 205 (17:42:15), 65 396 (17:43:00), 81 867 (17:43:30), 97 189 (17:44:00), 101 313 (17:44:30), 90 433 (17:46:00), 102 402 au plus (17:47:00, 27 s après la fin du palier), puis 87 148 (17:48:00), 62 419 (17:50:00), 33 677 (17:51:15), 18 181 (17:53:00), 806 au dernier échantillon (17:54:15, 7 min 42 s après la fin) : retour à zéro non observé (échantillonnage arrêté 5 min après la fin de `run.sh`). Outbox non relayée : au plus 288 lignes au palier, 918 au rattrapage. PostgreSQL pendant le rattrapage : 6 transactions en `WALWrite` derrière un `WalInitSync`/`WalSync`, pression d'E/S « full » 48 % (moyenne 60 s), Kafka à 164 % de CPU : le goulot du disque reste, même avec 22 Go libres.
  - Tir 3 (`tests/load/results/20270101T175833Z`, palier 18:00:38–18:05:38 UTC) : **tir invalide** : palier incomplet (180 898 requêtes sur 240 000), 776,9 req/s, p95 5 335 ms, p99 5 599 ms, **66,00 % d'erreurs**, 61 143 `degraded`, 13,78 % de `not-requested`, JMeter arrêté de force par `run.sh` après le palier. Instance mesurée : mémoire de 992 Mio dès 18:00:45 jusqu'à 1 024 Mio (18:03:15), CPU tombant par moments sous 1 % ; production figée à 126 610 demandes dès 18:04:30. Retard : 145 (17:59:15), 1 090 (17:59:45), 7 600 (18:00:15), 32 358 (18:00:45), 41 844 (18:01:15), 51 131 (18:03:15), 62 732 (18:04:15), 65 827 au plus, 65 120 (18:05:00), puis 51 230 (18:05:45), 35 310 (18:06:45), 12 579 (18:07:45), 6 401 (18:08:15), **0 à 18:08:45, 3 min 7 s après la fin du palier**, resté à 0 jusqu'à 18:12:15 ; outbox non relayée à 0 au même échantillon (au plus 342 lignes sur tout le tir). Le retour à zéro suit l'arrêt de la production, 4 min avant la fin du palier.
- **Critère d'acceptation 1 non tenu tel qu'écrit.** Sur les trois tirs par défaut à 6 consommateurs (après 1, 2 et 3), le retard du groupe `hospital-registry` n'est borné dans aucun : il croît pendant tout le palier effectif (jusqu'à 60 724, 102 402 et 65 827), et il ne revient à zéro dans la minute qui suit la fin du tir dans aucun (après 1 : 0 deux secondes après la fin, mais la production s'était arrêtée 2 min 30 s plus tôt ; après 2 : 806 encore 7 min 42 s après ; après 3 : 0 au bout de 3 min 7 s). Aucun de ces tirs n'est par ailleurs conforme côté instance mesurée (mémoire à 1 Gio, 23 à 66 % d'erreurs, palier incomplet pour 1 et 3). (Avant la décision du tir tmpfs, ci-dessous : l'entrée de `deferred-work.md` sur le consommateur des demandes restait ouverte et la case des tâches décochée ; l'entrée est désormais résolue avec réserve et la case cochée.) Hypothèse non vérifiée : un registre plus rapide écrit plus vite dans PostgreSQL et Kafka pendant le tir (3 lignes d'outbox et 2 capacités par demande) et aggrave la pression d'E/S subie par Kafka et l'instance mesurée ; les tirs de ce jour sont bien pires que celui de la story 8 (p99 136 ms) sur le même code d'instance.
- Tir « après » 4, PostgreSQL et Kafka sur tmpfs (2027-01-01, décidé avec l'utilisateur pour écarter le disque de la machine) : fichier Compose complémentaire hors dépôt passé par `COMPOSE_FILE` au seul projet `medhead-load` (`postgres` : `/var/lib/postgresql` en tmpfs 3 Go ; `kafka` : `/var/lib/kafka/data` en tmpfs 2 Go, `uid=1000,gid=1000`, sans quoi Kafka ne peut pas formater son répertoire) ; code de la story inchangé, 6 consommateurs, pool 10 ; démo arrêtée avant, relancée après ; `down -v` après le tir. `tests/load/results/20270101T185124Z`, montée 18:51:24, palier prévu 18:53:24–18:58:24 UTC : **tir non conforme côté instance mesurée** : palier incomplet (130 988 requêtes sur 240 000), 587,7 req/s servies, p99 2 611 ms, 0,04 % d'erreurs, 130 393 `degraded` (chemin OSRM en échec, CPU de la machine saturé), 25,60 % de `not-requested`, jusqu'à 15 897 fils JMeter actifs, JMeter arrêté de force après le palier ; dernière demande produite vers 18:57:15 (179 055 en tout). Retard : 821 (18:52:15), 8 857 (18:53:00), 19 527 (18:54:00), puis **plafonné entre 19 367 et 21 046 de 18:54:00 à 18:56:30**, 16 598 (18:57:00), 3 112 (18:57:15), **0 à 18:57:30**, moins de 30 s après la dernière demande produite, resté à 0 jusqu'à 19:08:30 ; outbox non relayée : au plus 543 lignes, 0 au même échantillon. Occupation des tmpfs : 917 Mo (PostgreSQL), 309 Mo (Kafka) ; mémoire disponible de la machine au plus bas 2,7 Go.
- **Critère d'acceptation 1 jugé tenu sur le tir tmpfs, avec réserve (décision de l'utilisateur, 2027-01-01).** Sans le disque de la machine, le retard reste borné (~20 000) au palier et revient à zéro, avec l'outbox, moins de 30 s après la dernière écriture. Réserve : la demande produite n'était que d'environ 600 req/s (instance mesurée limitée par le CPU partagé de la machine), pas 800 ; le critère sera revu au tir de référence de la story 9. La condition tmpfs des tirs devient une story à part (story 11), construite avant la story 9.
- Tests : `BedReservationCycleTest` tourne à 6 consommateurs dans un groupe propre (les contextes en cache des autres classes restent dans `hospital-registry`) : 6 consommateurs à une partition chacun et 30 demandes de 6 hôpitaux (un par partition) toutes confirmées ; 10 demandes par Kafka et 10 par le port sur 5 lits : exactement 5 confirmations, version de capacité 6 ; 20 demandes d'un hôpital à 10 lits décidées dans l'ordre d'envoi (ordre des séquences de l'outbox) ; demande rejouée après arrêt des consommateurs et offset ramené avant elle : une seule décision ; déclencheur qui fait échouer `processed_event` pour une demande : l'autre partition avance, offset committé ≤ offset de la demande, aucune décision, puis décision unique une fois le déclencheur retiré. `ReservationConsumerPropertiesTest` : bornes 1 et 6 acceptées, -1, 0 et 7 refusées.
- Vérification : `./mvnw -B -pl services/hospital-registry verify` vert (80 tests, dont 11 dans `BedReservationCycleTest` et 5 dans `ReservationConsumerPropertiesTest`). `gh pr checks` non lancé : pas de PR (commit et push hors du périmètre de cet agent). Démo arrêtée pendant les mesures puis relancée (après chaque série de tirs).

## Plan Change Log

- 2027-01-01 — critère 1 non tenu sur disque (tirs après 1 à 3) ; l'utilisateur décide de le juger sur un tir avec PostgreSQL et Kafka en tmpfs, avec la réserve d'une demande à ~600 req/s, et de faire de la condition tmpfs une story 11. Critère non reformulé.

## Review Triage Log

### 2027-01-01 — Review pass
- verdicts: 5 findings — high 0, medium 2, low 2, false 1, maybe-false 0
- findings:
  - `[medium]` `[reject]` Critère 1 non tenu tel qu'écrit : seul le tir tmpfs (hors dépôt, palier incomplet, ~588 req/s) le satisfait — réel, mais jugé tenu par l'utilisateur avec cette réserve (Plan Change Log, 2027-01-01) ; le corriger reviendrait à modifier le plan. Le retour à zéro (18:57:30) précède aussi la fin prévue du palier (18:58:24). Condition tmpfs portée par la story 11, critère revu au tir de référence de la story 9.
  - `[false]` `[reject]` Moitié CI du critère 2 non vérifiée — la PR n'existe pas encore ; la fusion automatique attend ses vérifications, contrôlées avant la story suivante.
  - `[low]` `[patch]` Implementation Notes contradictoires (entrée de `deferred-work.md` « reste ouverte », case « décochée ») avec la case cochée et l'entrée passée en « Traités » — phrase réécrite comme état d'avant la décision du tir tmpfs.
  - `[medium]` `[patch]` Les contextes en cache de `HospitalPublicationTest`, `ProcessedEventPurgeTest` et `ManagementEndpointsTest` consomment le même topic (groupe `hospital-registry`, désormais à 6) et peuvent décider des demandes de `BedReservationCycleTest` ; un consommateur d'un autre groupe en avance sur la partition peut décider une demande plus récente avant une plus ancienne et rendre `requestsOfAHospitalAreDecidedInTheirOrder` instable — `spring.kafka.listener.auto-startup=false` dans ces trois classes (aucune n'utilise le listener), Javadoc de `BedReservationCycleTest` mise à jour ; verify vert.
  - `[low]` `[reject]` `MAX_CONCURRENCY = 6` recopie le nombre de partitions de `infra/kafka/topics.yaml` — changer ce nombre impose un topic `.v2` (AD), donc une revue de ce code ; lier les deux demanderait de lire la configuration des topics au démarrage, complexité sans usage courant.

## Auto Run Result

- **Résumé** : consommateur des demandes de réservation de `hospital-registry` parallélisé (`@KafkaListener` à `concurrency` 6, de 1 à 6 validé au démarrage), pool d'écriture Hikari réglable (10) ; une transaction par demande, `processed_event`, verrouillage optimiste, `ack-mode: record`, F14, topic et 6 partitions inchangés.
- **Fichiers** : `BedReservationListener.java` (concurrency), `ReservationConsumerProperties.java` (nouveau, bornes 1–6), `DataSourceConfiguration.java` (`HikariDataSource` lié à `db.write.hikari`), `application.yml` et `compose.yaml` (`MEDHEAD_HOSPITAL_REGISTRY_RESERVATIONS_CONCURRENCY`, `MEDHEAD_HOSPITAL_REGISTRY_DB_WRITE_POOL_SIZE`), `BedReservationCycleTest.java` (6 consommateurs, toute la matrice), `ReservationConsumerPropertiesTest.java` (nouveau), `HospitalPublicationTest.java`, `ProcessedEventPurgeTest.java`, `ManagementEndpointsTest.java` (listener non démarré), `readme.md`, `deferred-work.md`.
- **Revue** : 2 correctifs (1 medium, 1 low), 0 report, 3 rejets (critère 1 : décision utilisateur avec réserve ; CI : `false`, PR à venir ; `MAX_CONCURRENCY` : low, changement de partitions soumis à un topic `.v2`).
- **Revue de suivi recommandée** : non (aucun high, un seul medium corrigé) ; correctifs : high 0, medium 1, low 1.
- **Vérification** : `./mvnw -B -pl services/hospital-registry verify` vert, 80 tests (un passage en erreur sur un port Testcontainers déjà pris, infrastructure, relancé une fois ; vert à nouveau après les correctifs) ; tirs consignés dans Implementation Notes (trois sur disque non conformes, un sur tmpfs).
- **Risques résiduels** : critère 1 tenu seulement sur tmpfs et à ~600 req/s de demande ; sur le disque de la machine, le registre reste limité par les `fsync` du WAL (entrée ouverte de `deferred-work.md`) ; à revoir au tir de référence de la story 9, après la story 11.

## Design Notes

- Ordre par hôpital : une partition n'est lue que par un consommateur à la fois ; avec `concurrency` ≤ 6 et un listener par enregistrement, l'ordre d'une partition est gardé. Les fils virtuels ne changent pas ce modèle.
- Départ mesuré (story 8) : ~400 demandes/s, ~780 lignes d'outbox/s au rattrapage.

## Verification

**Commands:**
- `./mvnw -B -pl services/hospital-registry verify` -- expected: vert.
- `docker compose -p medhead stop`, puis `tests/load/run.sh --keep`, retard échantillonné toutes les 15 s par `docker compose -p medhead-load exec -T kafka /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server localhost:9092 --describe --group hospital-registry` et outbox par `psql` -- expected: borné au palier, 0 dans la minute après le tir ; puis `docker compose -p medhead-load --profile load --profile observability down -v` et `docker compose -p medhead start`.
- `gh pr checks` -- expected: tous verts.
