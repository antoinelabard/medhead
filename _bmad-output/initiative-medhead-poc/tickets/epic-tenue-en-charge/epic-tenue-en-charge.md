---
type: epic
title: "La tenue en charge de l'API est prouvée et mesurée"
parent: initiative-medhead-poc
covers: [R8, R15]
sources: []
companions: []
after: []
refined: false
risk: high
---

# La tenue en charge de l'API est prouvée et mesurée

## Description

Répond à la première préoccupation des parties prenantes : un plan JMeter versionné, joué hors CI contre l'image Docker d'une instance de l'API, prouve moins de 200 ms jusqu'à 800 requêtes par seconde. Prometheus et Grafana, dans leurs propres conteneurs, affichent en direct la latence p95/p99, le débit et le taux d'erreur face aux seuils ; un tableau de bord versionné est provisionné automatiquement. Les optimisations de l'API nécessaires pour atteindre les seuils font partie de cet epic.

## Outcome

Le comité dispose d'une mesure reproductible et observable de la tenue en charge, reprise telle quelle dans le reporting.

## Done when

- Le rapport JMeter montre moins de 200 ms de temps de réponse à 800 requêtes par seconde sur une instance aux ressources limitées.
- Pendant le test, le tableau de bord Grafana affiche latence p95/p99, débit et erreurs avec les seuils en référence.
- Le plan, la configuration de supervision et la procédure de lancement sont versionnés et décrits dans la section du readme propre à cet epic.

## Boundaries

- Le test de charge ne devient pas une étape de la CI (Decision 2026-11-23).
- La supervision de tous les services et la collecte des journaux appartiennent à initiative-socle-production.
- Aucun service ne lit `bed-reservation-confirmed` ni `bed-reservation-rejected` : l'appelant ignore qu'une recommandation `requested` a pu être rejetée. Accepté pour la PoC (AD-5, copie locale éventuellement cohérente), hors de cet epic ; à reprendre par la fondation production-ready (Decision 2026-12-15, rétrospective de epic-recommandation-hopital, F4).

## References

- parent — _bmad-output/initiative-medhead-poc/initiative-medhead-poc.md, Requirements R8, R15

## Notes

- Decision: 2026-12-15 — reports à trancher au raffinement de cet epic (dans ou hors périmètre), chacun avec sa source :
  - F9 : le registre rejoue un arriéré de demandes périmées ; durée de validité d'une demande et motif de rejet `expired` (changement de schéma). Source : _bmad-output/initiative-medhead-poc/tickets/epic-recommandation-hopital/epic-recommandation-hopital-retrospective.md, F9.
  - F12 : l'outbox du registre n'est jamais purgée ; purge comme `ProcessedEventPurge`. Source : même rétrospective, F12.
  - F14 : réessais illimités du consommateur des demandes (`FixedBackOff`), sans métrique ni santé. Source : même rétrospective, F14.
  - F17 : le préchauffage d'OSRM ne couvre qu'un trajet ; premier appel froid ailleurs dans l'emprise → vol d'oiseau. Source : même rétrospective, F17.
  - Premier envoi Kafka à froid (`not-requested` au premier appel après démarrage ou inactivité) et client Keycloak `medhead-load-test` à réserver au profil `load`. Source : `_bmad-output/initiative-medhead-poc/deferred-work.md`, section « Traités » (reportés explicitement à cet epic).
