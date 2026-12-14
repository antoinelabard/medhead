---
title: 'Chaque recommandation publie sa demande de réservation de lit'
type: feature
ticket: '5'
created: '2026-12-07'
status: built
baseline_revision: '1e9149500c53c8aec05e159f50d0d4869ca76a2d'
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

**Problem:** Une recommandation ne déclenche aucune réservation : le scénario de référence exige qu'un événement de réservation soit publié (R2 de l'epic).

**Approach:** Chaque recommandation réussie publie `bed-reservation-requested` sur Kafka, par un producteur idempotent qui attend l'accusé au plus 50 ms. La réponse porte un `recommendationId` et `reservation: "requested"`, ou `"not-requested"` sans accusé dans le délai, avec une métrique d'échec. Aucun événement sans recommandation.

## Boundaries & Constraints

**Always:** AD-3, AD-4, AD-5, AD-12, AD-15. Propres à cette story :
- topic `medhead.beds.bed-reservation-requested.v1`, clé `hospitalId`, CloudEvents binaire (`ce_source` = `/services/recommendation-service`, `ce_type` = nom du topic) ; payload `{recommendationId, hospitalId, specialty, requestedAt}` validé par `contracts/events/bed-reservation-requested.v1.schema.json` ; ni coordonnées ni donnée patient ;
- `recommendationId` UUID, présent dans la réponse et dans l'événement ;
- délai `MEDHEAD_RECOMMENDATION_SERVICE_PUBLISH_TIMEOUT` (50 ms) couvrant tout l'envoi, blocage du producteur compris ; jamais d'envoi sans attente ;
- `enable.idempotence=true`, `acks=all` ;
- métrique `medhead_reservation_publish_failures_total` (compteur Micrometer `medhead.reservation.publish.failures`, étiquette `service`) ;
- sans accusé dans le délai, la recommandation est quand même renvoyée.

**Never:** consommation des demandes, décrément des lits, confirmations (story 6) ; disjoncteur et tests avec Kafka coupé (story 7) ; outbox côté `recommendation-service` (il ne possède pas de base, AD-6).

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Recommandation | Fred Brooks recommandé, Kafka accuse | 200 `{recommendationId, …, reservation: "requested"}` ; un événement de même `recommendationId`, `hospitalId` de Fred Brooks, conforme au schéma | — |
| Accusé en retard | accusé au-delà du délai | 200 `reservation: "not-requested"`, compteur +1 | avertissement sans contenu |
| Envoi en échec | erreur du producteur | 200 `reservation: "not-requested"`, compteur +1 | idem |
| Refus | `no-hospital-available`, `unknown-specialty`, `location-out-of-area` | aucun événement | — |
| Recommandation dégradée | OSRM en échec | réservation demandée comme pour une recommandation par la route | — |

</frozen-after-approval>

## Code Map

- `contracts/openapi/medhead-api.yaml` -- `Recommendation` : ajouter `recommendationId` et `reservation` (requis).
- `contracts/events/` -- modèle des deux schémas d'état existants.
- `services/recommendation-service/.../application/RecommendHospital.java`, `RecommendationResult.java` -- le cas `Recommended` doit porter `recommendationId` et l'état de la réservation.
- `services/recommendation-service/.../adapters/in/web/RecommendationsController.java` -- `toDto`.
- `services/hospital-registry/.../adapters/out/outbox/OutboxRelay.java` -- modèle d'en-têtes CloudEvents.
- `services/recommendation-service/src/main/resources/application.yml` -- `spring.kafka` (seul `bootstrap-servers` aujourd'hui).
- `services/recommendation-service/src/test/.../support/StateEventPublisher.java`, `Contracts` -- validation de schéma, consommation de test ; `bdd/RecommandationSteps.java`.

## Tasks & Acceptance

**Execution:**
- [ ] `contracts/events/bed-reservation-requested.v1.schema.json`, `contracts/openapi/medhead-api.yaml` -- schéma de l'événement ; réponse enrichie.
- [ ] `domain/BedReservationRequest` -- `recommendationId`, `hospitalId`, `specialty`, `requestedAt`.
- [ ] `application/port/BedReservationPublisher` -- publie et dit si l'accusé est arrivé dans le délai.
- [ ] `application/RecommendHospital` -- après une recommandation (par la route ou en repli) : identifiant, horodatage (`Clock`), publication, résultat enrichi ; rien sur un refus.
- [ ] `adapters/out/kafka/KafkaBedReservationPublisher` -- `KafkaTemplate`, en-têtes CloudEvents, attente bornée par le délai restant, compteur d'échecs ; préchauffage des métadonnées du topic au démarrage.
- [ ] `application.yml` -- producteur idempotent, `acks=all`, `max.block.ms` borné, délai de publication.
- [ ] Contrôleur -- `recommendationId`, `reservation`.
- [ ] Tests -- application (publication seulement sur recommandation, `not-requested` sur échec) ; adaptateur avec Kafka réel (événement, en-têtes, schéma) et avec un envoi qui n'aboutit pas (délai respecté, compteur) ; contrat de la réponse ; aucun événement sur refus ; Cucumber : publication vérifiée dans le scénario Fred Brooks.
- [ ] `compose.yaml`, `.env.example`, `readme.md` -- délai de publication, réponse et événement documentés.

**Acceptance Criteria:**
- Given la CI, when « Tests Java » tourne, then un consommateur de test voit l'événement conforme pour chaque recommandation, aucun sur un refus, et le scénario Cucumber Fred Brooks vérifie la publication.
- Given la PoC, when on obtient une recommandation, then le topic `bed-reservation-requested` contient l'événement de son `recommendationId`.

## Implementation Notes

- Implémenté directement dans la session (sans sous-agent de code).
- `KafkaBedReservationPublisher` : échéance unique calculée à l'entrée de `publish`, `send` puis `get` sur le temps restant ; compteur Micrometer `medhead.reservation.publish.failures{service=recommendation-service}` ; préchauffage `partitionsFor` en boucle (5 s au plus) dans un `ApplicationRunner`.
- `max.block.ms` aligné sur le délai par un `DefaultKafkaProducerFactoryCustomizer` (`ReservationProducerConfiguration`) : une seule variable de délai.
- Test de délai : la construction du simulacre Mockito sortie de la mesure (0,8 s au premier appel, faux échec) ; suite complète verte trois fois de suite.
- Vérifié : `./mvnw -B verify` vert (140 tests) ; PoC : réponses `requested` avec événement de même `recommendationId`, en-têtes CloudEvents, sans coordonnées ; refus sans événement. La première demande après démarrage a répondu `not-requested` mais l'événement a été livré (envoi à froid) : compromis d'AD-5, reporté à la story 7 (deferred-work.md).

## Plan Change Log

## Review Triage Log

**Passe 1 (lens quick)** — high 0, medium 2, low 4. Aucun intent_gap ni bad_plan : tout en patch.

| # | Constat | Verdict | Route | Preuve / action |
|---|---------|---------|-------|-----------------|
| 1 | Tests exigeant `requested` avec le délai de 50 ms : le premier envoi à froid le dépasse (constaté sur la PoC), échec aléatoire possible en CI | medium | patch | Vérifié. `IntegrationTest` porte le délai de publication à 5 s, comme celui d'OSRM ; le délai réel reste couvert en test unitaire. |
| 2 | Le readme cite `medhead_reservation_publish_failures_total`, illisible tant que l'endpoint Prometheus n'existe pas | low | patch | Vérifié (exposition `health,metrics` seulement). Readme : nom Micrometer, lecture sur `/actuator/metrics`, nom Prometheus avec l'epic tenue en charge. |
| 3 | Configuration du producteur (`acks`, idempotence, `max.block.ms`) non vérifiée | medium | patch | `ReservationProducerConfigurationTest` lit la configuration du `ProducerFactory` réellement construit. |
| 4 | Promesse « ne lève jamais » du port non protégée dans le cas d'usage | low | patch | Filet dans `RecommendHospital` : exception → `not-requested` ; test. |
| 5 | Délai de publication non validé | low | patch | Délai nul ou négatif refusé à la construction des propriétés (démarrage) ; test. |
| 6 | Ordre des imports et des champs dans `RecommendHospitalTest` | low | patch | Corrigé. |

Vérification après patchs : `./mvnw -B verify` vert deux fois de suite (143 tests).

## Design Notes

- Un accusé arrivé après le délai peut quand même livrer l'événement : la réponse dit « non demandée » alors que le registre pourra traiter la demande. C'est le compromis d'AD-5 (« la confirmation fait foi »), tracé ici pour la story 6.
- `max.block.ms` est borné par le délai : sans cela, un producteur sans métadonnées bloque jusqu'à 60 s. Le préchauffage au démarrage évite que la première recommandation paie la récupération des métadonnées.

## Verification

**Commands:**
- `./mvnw -B verify` -- expected: BUILD SUCCESS.
- PoC : `POST` authentifié pour Fred Brooks → `reservation: "requested"` ; lecture du topic `medhead.beds.bed-reservation-requested.v1` → événement du même `recommendationId`, sans coordonnées.
