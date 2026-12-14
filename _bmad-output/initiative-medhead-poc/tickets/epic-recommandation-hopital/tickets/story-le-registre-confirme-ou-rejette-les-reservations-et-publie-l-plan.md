---
title: 'Le registre confirme ou rejette les réservations et publie la nouvelle capacité'
type: feature
ticket: '6'
created: '2026-12-14'
status: built
baseline_revision: '8e274686df6371b217eead80d48305b07e4f236a'
route: full
route_source: auto
risk: medium
review: quick
review_source: pinned
lenses_ran: [quick]
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/initiative-medhead-plateforme/architecture-medhead-plateforme/architecture-medhead-plateforme.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Les demandes de réservation publiées par la story 5 ne sont traitées par personne : aucun lit n'est décompté, aucune confirmation n'existe, et la copie locale garde une capacité fausse (R3).

**Approach:** `hospital-registry` consomme `bed-reservation-requested`, décide sur le primaire (décrément sous verrouillage optimiste, jamais sous zéro), enregistre l'`id` CloudEvents traité et écrit dans la même transaction la décision et le nouvel état de capacité dans l'outbox, que le relais existant publie.

## Boundaries & Constraints

**Always:** AD-3, AD-4, AD-5, AD-6, AD-13, AD-18. Propres à cette story :
- groupe `hospital-registry`, lecture depuis le plus ancien offset ; consommateur idempotent : table `processed_event` (id CloudEvents) écrite dans la transaction de la décision ; un doublon ne produit rien ;
- décrément conditionnel sur `capacity_version` (verrouillage optimiste), relu et retenté en cas de conflit ; la contrainte `available_beds >= 0` reste le dernier rempart ;
- confirmation : `bed-reservation-confirmed.v1` `{recommendationId, hospitalId, decidedAt}` puis `hospital-capacity-changed` (version + 1, lits − 1) ;
- rejet : `bed-reservation-rejected.v1` `{recommendationId, hospitalId, reason, decidedAt}`, `reason` ∈ `no-bed-available`, `unknown-hospital` ; capacité inchangée, aucun événement de capacité ;
- `MEDHEAD_HOSPITAL_REGISTRY_BED_REPLENISH` (faux par défaut) : après une confirmation, un second événement de capacité (version + 2) remet la capacité initiale, celle du dernier import (colonne `initial_beds`) ;
- message illisible (sans `ce_id` valide, payload non conforme) : journalisé sans contenu et ignoré ; erreur de base : retentée sans perte ;
- ni spécialité ni donnée patient dans les journaux ou les événements de décision.

**Never:** modification de `recommendation-service` (la copie locale consomme déjà la capacité) ; disjoncteur et Kafka coupé (story 7) ; envoi Kafka direct hors outbox ; topic de lettres mortes.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Confirmation | demande pour Fred Brooks, 2 lits, capacité v | `confirmed` ; capacité v + 1 à 1 lit | — |
| Aucun lit | demande pour Julia Crusher (0 lit) | `rejected`, `no-bed-available` ; pas d'événement de capacité | — |
| Hôpital inconnu | `hospitalId` absent du registre | `rejected`, `unknown-hospital` | — |
| Doublon | même `ce_id` reçu deux fois | une seule décision, un seul décrément | — |
| Concurrence | deux demandes simultanées, 1 lit | une confirmée, une rejetée ; jamais sous zéro | conflit de version : relecture, nouvel essai |
| Réapprovisionnement | `BED_REPLENISH=true`, confirmation | capacité v + 1 (lits − 1) puis v + 2 (capacité initiale) | — |
| Message illisible | sans `ce_id` ou JSON invalide | aucun effet, offset avancé | avertissement sans contenu |

</frozen-after-approval>

## Code Map

- `services/hospital-registry/.../domain/` -- `HospitalStateEvent` (scellée : profil, capacité), `HospitalCapacityChanged`, `HospitalId` : à réutiliser ; nouvelle racine scellée commune pour les événements d'outbox.
- `.../adapters/out/persistence/JdbcHospitalStore.java` -- `save` écrit l'outbox (`topicOf`, `payloadOf`) : extraire l'écriture d'outbox pour la partager ; l'import doit aussi écrire `initial_beds`.
- `.../adapters/out/outbox/OutboxRelay.java` -- inchangé : publie toute ligne d'outbox avec en-têtes CloudEvents.
- `.../application/ImportHospitals.java`, `port/HospitalStore.java` -- modèle de cas d'usage indépendant de Spring et de port transactionnel (`inTransaction`) ; `ApplicationConfiguration` assemble.
- `src/main/resources/application.yml` -- `spring.kafka` (producteur seul aujourd'hui) ; `db/migration/V1__…sql` : schéma `hospital`, `outbox`.
- `src/test/.../adapters/HospitalPublicationTest.java` -- modèle de test Postgres + Kafka (lecture de topic par `KafkaConsumer`, schéma via `support/Contracts`) ; `ArchitectureTest` contraint l'hexagone.
- `contracts/events/bed-reservation-requested.v1.schema.json` -- modèle des deux nouveaux schémas ; `infra/kafka/topics.yaml` déclare déjà les topics `confirmed` et `rejected`.
- Report « étape Cucumber et versions » (deferred-work) : non déclenché ici, la suite Cucumber de `recommendation-service` n'a pas de registre qui consomme ; reste reporté.

## Tasks & Acceptance

**Execution:**
- [ ] `contracts/events/bed-reservation-confirmed.v1.schema.json`, `bed-reservation-rejected.v1.schema.json` -- schémas.
- [ ] `db/migration/V2__bed_reservations.sql` -- `initial_beds` (rempli depuis `available_beds`), `processed_event (event_id uuid PK, processed_at)`.
- [ ] `domain/` -- `BedStock` (réserver, réapprovisionner, événement de capacité) ; décisions `BedReservationConfirmed` / `Rejected` ; racine scellée des événements d'outbox.
- [ ] `application/ProcessBedReservation` + `port/BedReservationPort` (entrant) et `port/BedReservationStore` (sortant : marquer traité, lire le stock, mise à jour conditionnelle, ajouter à l'outbox).
- [ ] `adapters/out/persistence/` -- implémentation JDBC du port sur la source d'écriture, écriture d'outbox partagée, `initial_beds` à l'import.
- [ ] `adapters/in/kafka/BedReservationListener` -- `@KafkaListener` groupe `hospital-registry`, lecture `ce_id`/`ce_type`, validation, gestion d'erreurs (illisible ignoré, reste retenté).
- [ ] `application.yml`, `ApplicationConfiguration` -- consommateur, `bed-replenish`.
- [ ] Tests -- domaine ; cas d'usage avec store en mémoire (toute la matrice, conflit puis succès) ; intégration Postgres + Kafka : confirmation et capacité conformes aux schémas, rejet, doublon, concurrence, réapprovisionnement, message illisible.
- [ ] `compose.yaml`, `.env.example`, `readme.md` -- variable de réapprovisionnement, cycle de réservation documenté.

**Acceptance Criteria:**
- Given la CI, when « Tests Java » tourne, then les tests d'intégration du registre prouvent confirmation, rejet, doublon unique et absence de lits négatifs, événements conformes aux schémas.
- Given la PoC démarrée, when on demande trois fois une cardiologie près de Fred Brooks (2 lits), then deux confirmations, puis la troisième demande reçoit `no-hospital-available` (`no-bed-available`) : la copie locale a reçu la capacité décrémentée.

## Implementation Notes

- Implémenté directement dans la session (sans sous-agent de code).
- Domaine : `RegistryEvent` (racine scellée des événements d'outbox, étendue par `HospitalStateEvent`), `BedStock` (réserver, réapprovisionner), `BedReservationRequest`, décisions `BedReservationConfirmed` / `BedReservationRejected` (`Reason`).
- Application : `ProcessBedReservation` (port `BedReservationPort`) : `markProcessed` d'abord, puis jusqu'à 5 essais de mise à jour conditionnelle ; au-delà, exception et annulation, la demande est retentée par le consommateur.
- Persistance : `OutboxWriter` extrait de `JdbcHospitalStore` et partagé ; `JdbcBedReservationStore` (`ON CONFLICT DO NOTHING`, `UPDATE … WHERE capacity_version = :expected`) ; l'import écrit `initial_beds`. Migration `V2__bed_reservations.sql`.
- Kafka : `BedReservationListener` (`@KafkaListener`, groupe `medhead.hospital-registry.reservations.group-id` = `hospital-registry`, `ack-mode: record`, `auto-offset-reset: earliest`) ; `DefaultErrorHandler` à réessais illimités toutes les secondes.
- Tests : `BedStockTest`, `ProcessBedReservationTest` (store en mémoire transactionnel), `BedReservationCycleTest` (Kafka et Postgres réels : confirmation, rejets, doublon, message illisible, 10 demandes concurrentes sur 3 lits), `BedReplenishTest` (consommateur arrêté, port appelé directement, pour ne pas mêler deux configurations dans le même groupe).
- Vérifié : `./mvnw -B verify` vert (162 tests) ; journaux sans contenu de message illisible ni spécialité. PoC (secrets Keycloak temporaires, absents du `.env` de l'utilisateur) : migration V2 appliquée sur la base existante ; trois demandes de cardiologie près de Fred Brooks : deux `requested` confirmées, capacité v5 à 1 lit puis v6 à 0, la troisième en `no-bed-available` ; registre redémarré ensuite pour rendre les lits.
- Constat PoC : au premier démarrage, le groupe neuf a lu depuis le début les trois demandes laissées par la vérification de la story 5 et épuisé Fred Brooks. Comportement voulu (aucune demande perdue pendant une indisponibilité du registre) ; un redémarrage réimporte les jeux.

## Plan Change Log

## Review Triage Log

**Passe 1 (lens quick)** — high 0, medium 2, low 3 (dont 1 rejeté). Aucun intent_gap ni bad_plan.

| # | Constat | Verdict | Route | Preuve / action |
|---|---------|---------|-------|-----------------|
| 1 | Le consommateur démarre pendant le rafraîchissement du contexte, avant `FixtureLoader` (`ApplicationRunner`) : sur une base neuve, une demande en attente est rejetée `unknown-hospital` pour toujours ; sur une base existante, l'import peut écraser un décrément | medium | patch | Vérifié (conteneurs démarrés au rafraîchissement, runners après). `autoStartup = "false"` et `ReservationListenerStarter` qui démarre le conteneur sur `ApplicationReadyEvent`, publié après les runners ; `spring.kafka.listener.auto-startup=false` le laisse arrêté. Vérifié sur la PoC. |
| 2 | Payload non conforme en partie accepté : `specialty` et `requestedAt` non exigés, `UUID.fromString` laxiste (`1-2-3-4-5`), `ce_specversion` ignoré ; aucun test avec en-têtes valides et payload non conforme | low | patch | Vérifié, écart à la matrice (« payload non conforme » ignoré). Champs requis du schéma contrôlés, UUID canoniques seulement, `ce_specversion` = `1.0` ; test : spécialité absente et UUID non canonique avec en-têtes valides, écartés. |
| 3 | `initial_beds` non réécrit quand l'import ne voit pas de différence avec les lits disponibles (fixture modifiée pour égaler un stock déjà décrémenté) | low | rejeté | Réel, mais il faut changer le jeu à la valeur exacte du stock décrémenté, réapprovisionnement désactivé, puis l'activer ; le corriger demande de porter la capacité initiale dans le domaine d'import. |
| 4 | Réapprovisionnement non vérifié sur Kafka ni contre le schéma | low | patch | `BedReplenishTest` lit le topic de capacité : versions 1, 2, 3 à 2, 1 et 2 lits, conformes au schéma ; le consommateur reste arrêté. |
| 5 | `processed_event` croît sans limite (une ligne par demande, AD-16 : 800 req/s) | medium | patch | Vérifié. `ProcessedEventPurge` horaire : supprime les identifiants de plus de 8 jours (rétention du topic 7 jours, AD-3, plus un jour de marge), index sur `processed_at` dans V2 ; test. |

Vérification après patchs : `./mvnw -B verify` vert (163 tests) ; PoC : V2 modifiée après son application locale, donc annulée à la main sur la base de développement (table, colonne, ligne d'historique) puis réappliquée ; démarrage sain, demande confirmée.

## Design Notes

- Réapprovisionnement en une seule mise à jour conditionnelle (lits = initiaux, version + 2) avec deux événements de capacité : la copie locale voit le décrément puis la remise, dans l'ordre de l'outbox.
- `processed_event` inséré en premier (`ON CONFLICT DO NOTHING`) : un doublon concurrent attend le commit du premier puis ne fait rien.
- Le redémarrage du registre réimporte les jeux : la capacité épuisée revient aux valeurs des jeux, par le chemin d'import existant.

## Verification

**Commands:**
- `./mvnw -B verify` -- expected: BUILD SUCCESS.
- PoC : `docker compose --profile app up -d --build --wait`, trois `POST` authentifiés près de Fred Brooks ; lecture des topics `bed-reservation-confirmed` et `hospital-capacity-changed`.
