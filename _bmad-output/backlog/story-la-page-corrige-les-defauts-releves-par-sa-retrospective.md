---
id: 3
type: story
title: "Les rapports E2E publiés disent qu'ils peuvent contenir le mot de passe de l'exécution"
parent: none
covers: []
after: []
refined: true
hitl: false
risk: medium
---

# Les rapports E2E publiés disent qu'ils peuvent contenir le mot de passe de l'exécution

## Description

La rétrospective de l'epic page de recherche (`_bmad-output/initiative-medhead-poc/tickets/epic-page-recherche/epic-page-recherche-retrospective.md`, action 1, S1) a relevé que le readme et le job E2E disent « masqués » des secrets qui peuvent figurer dans les rapports Playwright publiés en artefact (dépôt public). La documentation dit désormais ce qui est vrai : le masquage ne couvre que les journaux.

## Requirements

1. **La documentation dit où le mot de passe peut figurer** (S1)
   **Given** un test E2E qui échoue en CI, dépôt public
   **When** le rapport Playwright (trace, contexte d'erreur) est publié en artefact
   **Then** le readme et le commentaire du job disent que ce rapport peut contenir le mot de passe de `dispatcher`, que le masquage ne vaut que pour les journaux, et que ce mot de passe, tiré pour l'exécution, ne donne accès à rien une fois la pile détruite
   **And** ni le readme ni le job ne disent plus « masqués » pour les artefacts

## Boundaries

- Must not change: les réglages de trace Playwright, les étapes exécutables de la CI, le contrat OpenAPI, l'API, le realm Keycloak, le stockage des jetons (ADR du 2026-12-15).
- Hors périmètre : les exigences 2 à 5 de la version initiale (résultat périmé, 403, câblage de la session, documentation de l'émetteur et totaux des plans 3.1 et 3.2), consignées dans `_bmad-output/initiative-medhead-poc/deferred-work.md` ; les différés de la rétrospective.

## Notes

- Decision: 2026-12-15 — l'utilisateur limite la story au mot de passe dans les traces publiées et scinde les exigences 2 à 5 dans `deferred-work.md`.
- Decision: 2026-12-15 — option « Documenter » : une sonde locale a montré que le mot de passe figure dans la trace et dans `error-context.md` quelle que soit la façon de le saisir ; aucun réglage de trace ne change (plan de la story, PR #43).
