---
title: 'Une réservation non confirmée dans le délai aboutit après la reprise de Kafka'
type: chore
ticket: '4'
created: '2026-12-15'
status: built
baseline_revision: '686d7bb43e407637c2eb0d7c588d6bf769d5d926'
route: oneshot
route_source: auto
risk: low
review: quick
review_source: pinned
lenses_ran: [quick]
review_loop_iteration: 0
context: []
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** R2 et AD-5 disent désormais que `not-requested` signifie « non confirmée dans le délai » : la demande peut encore aboutir (décision du 2026-12-14, rétrospective de epic-recommandation-hopital, F3, action 4). Aucun test ne fige ce comportement.

**Approach:** Dans `ResilienceTest`, ordre 3 : après la reprise de Kafka, attendre que `medhead.beds.bed-reservation-requested.v1` contienne une demande portant le `recommendationId` de la recommandation renvoyée `not-requested` pendant le gel. Seul le test change ; le délai d'accusé (50 ms), `delivery.timeout.ms` et le producteur restent tels quels.

</frozen-after-approval>

## Implementation Notes

Voie oneshot : un seul fichier de test, quelques lignes.

- `ResilienceTest` (ordre 3, renommé `…ThenTheRequestStillLandsAndRecovers`) : après `unpause(KAFKA)`, attente (30 s) qu'une demande portant le `recommendationId` de la réponse `not-requested` figure sur le topic des demandes, lu par `TopicReader.readAll`, avant l'attente de retour à `requested`. Javadoc de la classe mise à jour.
- Le nom du topic est une constante locale : `KafkaBedReservationPublisher.TOPIC` est privé au paquet `adapters.out.kafka`, et le rendre public changerait le code de production (hors périmètre).
- `ResilienceTest` : 3/3 ; `./mvnw -B verify` : BUILD SUCCESS.

## Verification

**Commands:**
- `./mvnw -B -pl services/recommendation-service verify -Dtest=ResilienceTest -Dsurefire.failIfNoSpecifiedTests=false` -- expected: les 3 tests de ResilienceTest passent
- `./mvnw -B verify` -- expected: build et tests verts

## Review Triage Log

Revue rapide (1 lentille) : 3 constats — 0 high, 0 medium, 3 low (corrigés), 0 false.

- low, patch : la constante du topic était insérée sous le commentaire de `BUDGET`, qui restait orphelin ; déplacée au-dessus.
- low, patch : trois lignes de plus de 120 caractères (javadoc de la classe, signature de l'ordre 3) ; javadoc recoupé, signature coupée.
- low, patch : la demande était reconnue par une sous-chaîne du JSON ; le test lit désormais le champ `recommendationId` de la charge utile.

Après correction : `ResilienceTest` 3/3, `./mvnw -B verify` vert.
