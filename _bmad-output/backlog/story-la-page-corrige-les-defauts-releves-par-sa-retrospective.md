---
id: 3
type: story
title: "La page corrige les défauts relevés par sa rétrospective"
parent: none
covers: []
after: []
refined: true
hitl: false
risk: medium
---

# La page corrige les défauts relevés par sa rétrospective

## Description

La rétrospective de l'epic page de recherche (`_bmad-output/initiative-medhead-poc/tickets/epic-page-recherche/epic-page-recherche-retrospective.md`, actions 1 à 6) a relevé des défauts que chaque story, prise seule, ne pouvait pas voir. La page les corrige avant l'epic tenue en charge. Le premier, le mot de passe dans les traces publiées, passe avant les autres.

## Requirements

1. **Aucun secret dans un artefact public** (S1)
   **Given** un test E2E qui échoue en CI, dépôt public
   **When** le rapport Playwright et ses traces sont publiés en artefact
   **Then** le mot de passe de `dispatcher` n'y figure pas, ni dans la trace ni dans le rapport
   **And** le readme et le commentaire du job ne disent plus « masqués » pour les artefacts

2. **Un résultat ne survit pas à une saisie modifiée** (F1, F2)
   **Given** un hôpital ou un refus affiché
   **When** l'utilisateur change la spécialité ou une coordonnée, ou clique « Ma position »
   **Then** le résultat ou le refus précédent disparaît
   **And** « Ma position » ne remplace pas une coordonnée saisie pendant l'attente de la position

3. **Un accès refusé est dit tel quel** (F3)
   **Given** un utilisateur connecté sans le rôle `emergency-dispatcher`
   **When** l'API répond 403
   **Then** la page affiche un message d'accès refusé, pas « Service indisponible, réessayer. »

4. **Le câblage de la session est testé** (V1, V2)
   **Given** les vrais providers de `appConfig`
   **When** l'API répond 401
   **Then** un test échoue si `sessionInterceptor` n'est plus enregistré
   **And** un test vérifie qu'une session perdue ne relance qu'une seule connexion quand `logoffLocal` republie la perte de session

5. **La documentation dit vrai** (F7, M4)
   **Given** le commentaire d'`app.config.ts` et le readme
   **When** on lit la règle de l'émetteur
   **Then** ils disent que la même image vaut pour toute valeur de `MEDHEAD_PUBLIC_URL`, à condition d'ouvrir la page à cette URL
   **And** les totaux de revue des plans 3.1 et 3.2 correspondent à leurs journaux de tri

## Boundaries

- Must not change: le contrat OpenAPI, l'API, le realm Keycloak, le stockage des jetons (ADR du 2026-12-15).
- Hors périmètre : les différés de la rétrospective consignés dans `deferred-work.md`.
