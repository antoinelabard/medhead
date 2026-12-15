---
type: epic
title: "Une page Angular obtient la recommandation et l'affiche"
parent: initiative-medhead-poc
covers: [R5, R6, R7]
sources:
  - _bmad-output/initiative-medhead-poc/initiative-medhead-poc.md
companions:
  - _bmad-output/initiative-medhead-plateforme/architecture-medhead-plateforme/architecture-medhead-plateforme.md
after: []
refined: true
risk: medium
status: done
---

# Une page Angular obtient la recommandation et l'affiche

## Description

Une page Angular unique et sobre : l'utilisateur s'authentifie, choisit une spécialité NHS, saisit ses coordonnées GPS ou utilise la géolocalisation du navigateur, et voit l'hôpital recommandé ou le motif d'absence renvoyé par l'API. Le scénario de référence est vérifié de bout en bout.

## Outcome

Un utilisateur obtient la recommandation depuis son navigateur sans connaître l'API, et le comité voit le parcours complet fonctionner.

## Requirements

- R1 (parent R5): depuis la page servie par `edge`, un utilisateur connecté choisit une spécialité NHS, saisit des coordonnées GPS ou utilise la géolocalisation du navigateur, et voit l'hôpital recommandé : nom, distance, lits disponibles, et la mention d'une estimation à vol d'oiseau quand la réponse est `degraded`.
- R2 (parent R5): quand aucun hôpital ne convient ou que la demande est refusée (`no-hospital-available` avec son motif, `location-out-of-area`, `unknown-specialty`), la page affiche le motif ; une coordonnée invalide est signalée avant tout appel ; une API indisponible donne un message explicite.
- R3 (parent R6): la page obtient un jeton Keycloak par Authorization Code avec PKCE (client `medhead-frontend`) et le transmet à l'API ; sans session valide, l'utilisateur est renvoyé vers la connexion ; aucune coordonnée ni recommandation n'est conservée dans le navigateur.
- R4 (parent R7): le front a ses tests unitaires Vitest ; les scénarios E2E Playwright (Fred Brooks, aucun hôpital) s'exécutent en CI contre la pile Compose, rapports publiés.

## Constraints

- Architecture AD-10 (client public `medhead-frontend`, PKCE S256), AD-11 (`edge` seul point d'entrée, `frontend` statique), AD-12 (client généré, coordonnées jamais dans une URL, Problem Details), AD-14, AD-17 (Vitest, Playwright, données de scénario).
- Playwright : version exacte épinglée dans cet epic, après vérification de sa page de releases (report de la rétrospective du socle, F4).

## Done when

- Depuis la page, un utilisateur authentifié obtient Fred Brooks pour la cardiologie près de Fred Brooks, en test E2E exécuté par la CI.
- Le motif est affiché quand aucun hôpital ne convient.
- Les tests unitaires du front passent en CI et l'image Docker du front démarre avec le reste de la PoC.

## Boundaries

- R6 : cet epic obtient et transmet le jeton côté navigateur ; la protection de l'API appartient à epic-recommandation-hopital.
- Pas de visuel élaboré (mission §Front-end).

## References

- parent — _bmad-output/initiative-medhead-poc/initiative-medhead-poc.md, Requirements R5, R6, R7
- architecture — _bmad-output/initiative-medhead-plateforme/architecture-medhead-plateforme/architecture-medhead-plateforme.md, AD-10, AD-11, AD-12, AD-14, AD-17, Structural Seed (`tests/e2e/`)
- retrospective — _bmad-output/initiative-medhead-poc/tickets/epic-socle-plateforme/epic-socle-plateforme-retrospective.md, F4 et action 3 (test de fumée Compose)

## Notes

- Decision: 2026-12-15 — connexion par `angular-auth-oidc-client` (bibliothèque OIDC certifiée, non liée à Keycloak : PKCE, renouvellement, intercepteur) ; écartés : `keycloak-angular`, flux PKCE écrit à la main.
- Decision: 2026-12-15 — E2E en CI : un job démarre toute la pile Compose sur le runner, puis Playwright ; il porte aussi le test de fumée de la rétrospective du socle (action 3 : seul `edge` publie un port, `/actuator` en 404).
- Decision: 2026-12-15 — données E2E : pile neuve en CI ; aucun test ne suppose un nombre de lits précis.
- Decision: 2026-12-15 — tests E2E dans `tests/e2e/` (graine structurelle de l'architecture).
- Decision: 2026-12-15 — 6 stories approuvées ; traceur = story 1 (Fred Brooks depuis la page connectée), puis story 2 (E2E en CI), la moins certaine ; 4 et 5 parallèles à 2 après 1 ; refactor sweep en clôture.
- Decision: 2026-12-15 — epic close à la demande de l'utilisateur : rétrospective acceptée avec points ouverts (epic-page-recherche-retrospective.md, PR #40) ; stories 3.1 à 3.6 à done. Restent suivis hors de cet epic : les 10 actions de la rétrospective (mot de passe E2E dans les traces publiées, résultat périmé, 403, câblage de l'intercepteur de session, règles de méthode), la publication des images sans attendre les E2E (deferred-work.md) et les reports de la rétrospective précédente.
