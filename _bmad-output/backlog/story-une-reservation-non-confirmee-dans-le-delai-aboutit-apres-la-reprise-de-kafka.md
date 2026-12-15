---
id: 4
type: story
title: "Une réservation non confirmée dans le délai aboutit après la reprise de Kafka"
parent: none
covers: []
after: []
refined: true
hitl: false
risk: low
---

# Une réservation non confirmée dans le délai aboutit après la reprise de Kafka

## Description

R2 et AD-5 disent désormais que `not-requested` signifie « non confirmée dans le délai » : la demande peut encore aboutir (décision du 2026-12-14, rétrospective de epic-recommandation-hopital, F3, action 4). Un test fige ce comportement, observé sur la PoC mais jamais vérifié.

## Requirements

1. **La demande arrive après la reprise**
   **Given** Kafka figé, une recommandation renvoyée `not-requested`
   **When** Kafka reprend
   **Then** la demande `bed-reservation-requested` de cette recommandation arrive sur le topic, avec son `recommendationId`
   **And** le test fait partie de `ResilienceTest` (ordre 3), exécuté par `./mvnw -B verify`

## Boundaries

- Must not change: le délai d'attente de l'accusé (50 ms), `delivery.timeout.ms`, le comportement du producteur ; seul le test est ajouté.
