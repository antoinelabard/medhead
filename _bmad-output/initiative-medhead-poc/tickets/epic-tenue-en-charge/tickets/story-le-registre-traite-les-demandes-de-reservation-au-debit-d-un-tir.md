---
id: 10
type: story
title: "Le registre traite les demandes de réservation au débit d'un tir"
parent: epic-tenue-en-charge
covers: [R4]
after: [8]
refined: true
hitl: false
risk: medium
---

# Le registre traite les demandes de réservation au débit d'un tir

## Description

Au tir de la story 8 (`tests/load/results/20270101T135049Z`), le consommateur des demandes de réservation de `hospital-registry` traite environ 400 demandes/s quand `recommendation-service` en publie environ 800/s : 151 339 demandes de retard 2 min 30 s après le tir, et l'outbox encore alimentée 12 min 30 s après. Un seul fil consomme les 6 partitions, avec une transaction d'environ sept allers-retours par demande et un commit d'offset par enregistrement. La story fait suivre au consommateur le débit d'un tir, sans toucher aux garanties de la réservation.

## Requirements

1. **Le consommateur suit le tir** (R4)
   **Given** un tir par défaut lancé par `tests/load/run.sh`, démo arrêtée
   **When** le palier de 800 req/s tourne
   **Then** le retard du groupe `hospital-registry` sur le topic des demandes reste borné (échantillon toutes les 15 s)
   **And** ce retard et les lignes non relayées de l'outbox reviennent à zéro dans la minute qui suit la fin du tir

2. **Les garanties de la réservation sont inchangées** (R4)
   **Given** plusieurs demandes traitées en parallèle, pour un même hôpital et pour des hôpitaux différents
   **When** elles sont décidées
   **Then** les lits ne descendent jamais sous zéro, une demande rejouée n'est décidée qu'une fois (`processed_event`), et les demandes d'un même hôpital sont décidées dans l'ordre de leur partition
   **And** un test d'intégration passant par le listener Kafka le prouve

3. **Le topic et ses partitions ne changent pas** (R4)
   **Given** le topic `medhead.beds.bed-reservation-requested.v1` à 6 partitions, clé `hospitalId`
   **When** la story se termine
   **Then** le topic, sa clé, ses contrats et ses 6 partitions sont inchangés
   **And** les réglages ajoutés (parallélisme, taille de lot) sont exposés par des variables `MEDHEAD_HOSPITAL_REGISTRY_*`, avec leurs défauts fixés par la mesure et consignés

Verify: pendant un tir par défaut, le retard du consommateur des demandes reste borné au palier et revient à zéro, avec l'outbox, dans la minute qui suit la fin du tir ; le test d'intégration par le listener prouve lits jamais négatifs, décision unique et ordre par hôpital.

## Boundaries

- Must not change: AD-4 (clé `hospitalId`, consommateurs idempotents), AD-5 (décrément sous verrouillage optimiste sur le primaire, `processed_event` dans la même transaction), AD-6 (relais de la story 8), nombre de partitions (un changement imposerait un topic `.v2`).
- Must not change: `recommendation-service`, le délai d'accusé de 50 ms, les contrats d'événements.
- Out of scope: F14 (réessais illimités du consommateur, sans métrique ni santé), laissé à la fondation production-ready.

## References

- parent — _bmad-output/initiative-medhead-poc/tickets/epic-tenue-en-charge/epic-tenue-en-charge.md, Requirements R4
- architecture — _bmad-output/initiative-medhead-plateforme/architecture-medhead-plateforme/architecture-medhead-plateforme.md, AD-4, AD-5, AD-6
- sister — _bmad-output/initiative-medhead-poc/tickets/epic-tenue-en-charge/tickets/story-le-relais-de-l-outbox-suit-le-debit-d-un-tir-plan.md, Implementation Notes (mesures du tir)
- deferred-work — _bmad-output/initiative-medhead-poc/deferred-work.md, entrée « consommateur des demandes de réservation »

## Notes

- Decision: 2027-01-01 — story ajoutée après la story 8, dont le critère de retour à zéro a été reformulé (« après la dernière écriture ») ; elle porte le retour à zéro dans la minute qui suit la fin du tir (choix utilisateur).
- Decision: 2027-01-01 — placée avant la story 9 : les tirs de référence de la 9 et de la 6 tournent avec le registre définitif (choix utilisateur).
- Decision: 2027-01-01 — l'agent arrête et relance lui-même la pile de démonstration autour des tirs (choix utilisateur).
- Decision: 2027-01-01 — critère 1 non tenu sur le disque de la machine ; jugé tenu sur un tir PostgreSQL et Kafka en tmpfs (retard borné vers 20 000, zéro en moins de 30 s), avec la réserve d'une demande à ~600 req/s, à revoir au tir de référence de la story 9 ; condition tmpfs portée par la story 11 (choix utilisateur).
- Waits on 8 because: même service, même outbox ; le retour à zéro de l'outbox suppose le relais de la story 8.
