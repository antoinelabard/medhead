---
title: "hospital-registry publie l'état des hôpitaux du scénario sur Kafka"
type: feature
ticket: '1'
created: '2026-12-07'
status: built
baseline_revision: '06c4ba9908f65ff2450a52292945b59e1d7f86fa'
route: full
route_source: auto
risk: high
review: quick
review_source: pinned
lenses_ran: [quick]
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/initiative-medhead-plateforme/architecture-medhead-plateforme/architecture-medhead-plateforme.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** `hospital-registry` n'a ni données ni événements : la copie locale de la recommandation (story 9) n'a rien à consommer.

**Approach:** Le registre importe `contracts/fixtures/scenario.json` dans PostgreSQL et publie l'état complet de chaque hôpital (profil, capacité) sur les deux topics d'état via une outbox relayée vers Kafka. Plus le cache CI du wrapper Maven.

## Boundaries & Constraints

**Always:** AD-1, AD-2, AD-3, AD-4, AD-6, AD-13, AD-14, AD-15, AD-18 de l'architecture (dans `context`). Propres à cette story :
- `version` tirée de deux colonnes (`profile_version`, `capacity_version`) : seule celle du topic modifié augmente ;
- `ce_source` = `/services/hospital-registry` ; `ce_type` = nom du topic ;
- deux chemins de base `MEDHEAD_HOSPITAL_REGISTRY_DB_WRITE_URL` et `_READ_URL` déclarés (décision 2026-12-07) ; import et outbox sur l'écriture ;
- les tests créent les topics depuis `infra/kafka/topics.yaml`.

**Never:** recommandation ou consommateur côté `recommendation-service` (story 9) ; réservations (stories 5, 6) ; `bbox.json` (story 2) ; API REST ou route `edge` vers le registre ; création de topic par le service ; envoi Kafka hors relais.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Premier import | base vide, jeu `scenario` | 3 hôpitaux ; 3 messages par topic d'état, `version` 1 | — |
| Réimport identique | redémarrage, même jeu | aucune ligne d'outbox, versions inchangées | — |
| Capacité modifiée | même hôpital, lits différents | seul `hospital-capacity-changed` reçoit version +1 | — |
| Fixture invalide | lits < 0, nom vide, aucune spécialité | démarrage refusé, message nommant le code | aucune écriture partielle |
| Kafka indisponible | lignes d'outbox en attente | relayées dans l'ordre au retour de Kafka | réessai au cycle suivant |

</frozen-after-approval>

## Code Map

- `contracts/reference/specialties.json` -- codes valides des fixtures (`cardiology`, `immunology`, `diagnostic-neuropathology`).
- `services/recommendation-service/pom.xml` -- modèle : contrats embarqués (`targetPath`), propriété Surefire `medhead.contracts.dir`, `json-schema-validator` 3.0.9.
- `services/recommendation-service/src/test/.../SpecialtiesApiContractTest.java` -- modèle de validation JSON Schema (Jackson 3 `tools.jackson`).
- `services/hospital-registry/` -- squelette hexagonal ; `ArchitectureTest` à garder ; `ManagementEndpointsTest` exigera PostgreSQL (Testcontainers).
- `services/hospital-registry/Dockerfile` -- ne copie pas encore `contracts/`.
- `pom.xml` racine -- BOM Testcontainers 2.0.5 et Flyway 13.13.0 déjà déclarés.
- `readme.md` -- « Démarrer la PoC » (l. 26), tableau des services (l. ~38), section de l'epic (l. ~209).

## Tasks & Acceptance

**Execution:**
- [ ] `contracts/fixtures/scenario.json` -- les 3 hôpitaux des exigences §Scénario `{code, name, latitude, longitude, availableBeds, specialties[]}`, Grand Londres, sans `hospitalId`.
- [ ] `contracts/events/hospital-{profile,capacity}-changed.v1.schema.json` -- JSON Schema 2020-12 des payloads d'AD-4, `additionalProperties: false`.
- [ ] `services/hospital-registry/pom.xml` -- JDBC, PostgreSQL, Flyway (`flyway-database-postgresql`), Kafka, Testcontainers, `json-schema-validator` ; fixtures embarquées.
- [ ] `…/db/migration/V1__hospitals_and_outbox.sql` -- `hospital`, `hospital_specialty`, `outbox` (`sequence` bigserial, `event_id` uuid unique, `topic`, `message_key`, `payload` jsonb, `published_at`).
- [ ] `domain/`, `application/` -- `Hospital` et ses invariants, `HospitalId.fromCode` ; `HospitalImportPort`, `ImportHospitals`, port `HospitalStore` (rien d'écrit si inchangé).
- [ ] `adapters/out/persistence/` -- `HospitalStore` en JDBC : upsert, version, lignes d'outbox, une transaction.
- [ ] `adapters/out/outbox/` -- relais planifié sous verrou consultatif PostgreSQL, envoi avec en-têtes CloudEvents, attente de l'accusé, `published_at`.
- [ ] `adapters/in/fixtures/` -- charge au démarrage les ressources de `MEDHEAD_HOSPITAL_REGISTRY_FIXTURES` (liste à virgules, vide = rien).
- [ ] `application.yml` -- deux sources, Flyway sur l'écriture, Kafka, fixtures, période du relais.
- [ ] Tests -- domaine ; `ImportHospitals` ; intégration Testcontainers PostgreSQL + Kafka couvrant la matrice (clés, en-têtes, JSON Schema) ; fixtures contre le référentiel.
- [ ] `compose.yaml`, `.env.example`, `services/hospital-registry/Dockerfile` -- `postgres:18.<x>` (étiquette exacte vérifiée), volume, `pg_isready`, `${MEDHEAD_POSTGRES_PASSWORD:?…}`, variables du registre, fixtures dans l'image.
- [ ] `.github/workflows/ci.yml` -- cache `~/.m2/wrapper` (SHA d'`actions/cache` existant), clé sur `.mvn/wrapper/maven-wrapper.properties`.
- [ ] `readme.md` -- `.env` obligatoire, PostgreSQL et registre décrits, lecture des topics d'état dans la section de l'epic.

**Acceptance Criteria:**
- Given un `.env` rempli, when `docker compose --profile app up -d --build --wait`, then tous les services sont sains et chaque topic d'état a un message par hôpital.
- Given `MEDHEAD_POSTGRES_PASSWORD` absent, when on démarre Compose, then l'échec nomme la variable.
- Given la CI, when « Tests Java » tourne, then Testcontainers et ArchUnit sont verts et rapportés.

## Implementation Notes

- Implémenté directement dans la session (sans sous-agent de code).
- `hospital-registry` : domaine `Hospital`, `HospitalId`, `RegisteredHospital` (versions par topic), événements scellés ; `ImportHospitals` derrière `HospitalImportPort` ; `JdbcHospitalStore` (JdbcClient, `SELECT … FOR UPDATE`, outbox) ; `OutboxRelay` (`pg_try_advisory_xact_lock`, arrêt au premier échec, en-têtes `ce_*`) ; `FixtureLoader` (tout valider avant d'écrire) ; `DataSourceConfiguration` (écriture primaire, lecture qualifiée `readDataSource`, sans consommateur encore).
- Readiness du registre : groupe `readinessState,db`.
- PostgreSQL `postgres:18.7-alpine` (dernière 18.x publiée au 2026-12-07), volume monté sur `/var/lib/postgresql` (disposition de l'image 18).
- Flyway 13.13.0 (épinglé par l'epic 1, au-dessus de la version gérée par Spring Boot 4.1.3) fonctionne avec l'autoconfiguration.
- Le relais renvoie le payload via `jsonb::text` : l'ordre des clés JSON est celui de PostgreSQL, sans effet pour les consommateurs.
- Vérifié : `./mvnw -B verify` vert (56 tests) ; Compose complet sain ; 3 messages par topic d'état avec en-têtes `ce_*` ; redémarrage du registre → « 0 created or changed », toujours 3 messages ; Compose sans `MEDHEAD_POSTGRES_PASSWORD` échoue en nommant la variable.

## Plan Change Log

- 2026-12-07 — périmètre réduit avant approbation : recommandation, copie locale et Cucumber passent en story 9 (deferred-work.md) ; plan condensé à la demande de l'utilisateur.

## Review Triage Log

**Passe 1 (lens quick)** — high 0, medium 4, low 4, false 0, maybe-false 0, rejeté 1 (partie de constat). Aucun intent_gap ni bad_plan : tout en patch.

| # | Constat | Verdict | Route | Preuve / action |
|---|---------|---------|-------|-----------------|
| 1 | `HospitalPublicationTest` dépend de l'ordre des tests (capacités de Beverly Bashir ajoutées par un autre test ; restauration sautée si une assertion échoue) | medium | patch | Vérifié : `hasSize(3)` échouerait si `changedCapacity…` passait avant. Test réécrit sur le premier message de chaque hôpital ; restauration en `finally`. |
| 2a | Version 1 vérifiée seulement pour le profil de Fred Brooks | low | patch | Assertions `version == 1` sur les 6 premiers messages. |
| 2b | « Kafka indisponible » et « fixture invalide » non testés contre de vrais conteneurs | low | rejeté | Comportement couvert par `OutboxRelayTest` (PostgreSQL réel, échec Kafka simulé) et `FixtureLoaderTest` (validation avant tout import) ; arrêter le conteneur Kafka partagé alourdirait la suite sans couvrir de logique nouvelle. |
| 3 | Premier enregistrement concurrent : `ON CONFLICT DO UPDATE` remettait les versions à 1 et ajoutait des événements version 1 (AD-4) | medium | patch | Vérifié : `FOR UPDATE` ne verrouille rien sur une ligne absente. `INSERT` simple pour un premier enregistrement (conflit = échec de la transaction), `UPDATE` sinon ; test `aConcurrentFirstRegistrationFailsInsteadOfResettingVersions`. |
| 4 | `send()` peut bloquer 60 s (`max.block.ms`) avant `sendTimeout`, transaction et verrou tenus | medium | patch | Vérifié (défaut Kafka). `max.block.ms` 5000, `request.timeout.ms` 5000, `delivery.timeout.ms` 10000 ; Javadoc de `sendTimeout` corrigée. |
| 5 | Fixtures : JSON invalide sans nom de fichier (`JacksonException` non attrapée) ; champ mal orthographié ignoré, lits implicitement à 0 | medium | patch | Vérifié : Jackson 3 lève une exception non vérifiée ; un `availableBeds` absent valait 0. Lecteur strict (champs inconnus, manquants, nuls) et message nommant la ressource ; 2 tests. Sous-constat `specialties: [null]` (NPE sans code) : low, rejeté (cas improbable, fichier versionné et testé). |
| 6 | `pg_isready` sans `-h` passe pendant le serveur d'initialisation qui n'écoute que sur le socket | low | patch | Comportement connu de l'entrypoint postgres ; `-h 127.0.0.1` ajouté. Démarrage sur volume neuf vérifié sans erreur. |
| 7 | Kafka de test avec auto-création des topics active, contraire à AD-3 | low | patch | `KAFKA_AUTO_CREATE_TOPICS_ENABLE=false` sur le conteneur de test. |
| 8 | `jackson-dataformat-yaml` utilisé sans être déclaré | low | patch | Dépendance de test déclarée (version gérée par Spring Boot). |
| 9 | `OutboxRelayProperties.pollInterval` jamais lu, défaut déclaré trois fois | low | patch | Composant supprimé ; seule la clé YAML lue par `@Scheduled` reste. |

Vérification après patchs : `./mvnw -B verify` vert (58 tests) ; Compose sur volumes neufs : tous les services sains, 3 messages par topic d'état, aucune erreur dans les journaux du registre.

## Design Notes

- `hospitalId` = `UUID.nameUUIDFromBytes(("medhead:hospital:" + code).getBytes(UTF_8))`.
- Le relais s'arrête au premier envoi en échec pour ne pas rompre l'ordre de séquence.
- Les coordonnées d'un hôpital ne sont pas une donnée patient : elles figurent dans l'événement de profil.
- Le helper de création des topics resservira en story 9 ; sa mise en commun relève du refactor sweep.

## Verification

**Commands:**
- `./mvnw -B verify` -- expected: BUILD SUCCESS.
- `docker compose --profile app up -d --build --wait` -- expected: tous les services sains.
- `docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server localhost:9092 --topic medhead.hospitals.hospital-profile-changed.v1 --from-beginning --timeout-ms 5000 --property print.headers=true --property print.key=true` -- expected: 3 messages avec en-têtes `ce_*` ; idem après `docker compose --profile app restart hospital-registry`.
