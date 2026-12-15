---
title: "Les coordonnées sont validées ou prises par la géolocalisation du navigateur"
type: feature
ticket: '4'
created: '2026-12-15'
status: ready-for-dev
baseline_revision: ''
route: oneshot
route_source: pinned
risk: low
review: quick
review_source: pinned
lenses_ran: []
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/initiative-medhead-poc/tickets/epic-page-recherche/epic-page-recherche.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Le traceur envoie à l'API ce qui est saisi. Une coordonnée vide, hors bornes ou mal écrite produit un appel inutile, et la géolocalisation du navigateur promise par R5 n'existe pas (epic R1, R2).

**Approach:**
- **Validation avant appel :** les deux champs sont requis. Latitude de -90 à 90, longitude de -180 à 180, en nombre décimal, avec le point ou la virgule comme séparateur. Le bouton « Rechercher » reste inactif tant que la saisie est invalide, et chaque champ fautif dit pourquoi.
- **Bouton « Ma position » :** il appelle la géolocalisation du navigateur (haute précision non requise, délai de 10 s) et remplit les deux champs, arrondis à 4 décimales, sans lancer la recherche.
- **Échecs de géolocalisation :** refus, position indisponible, délai dépassé et API absente sont signalés. La saisie manuelle reste possible dans tous les cas.

## Boundaries & Constraints

**Always:**
- La position obtenue n'est conservée que dans le formulaire, jamais dans le stockage du navigateur (epic R3).
- La géolocalisation n'est demandée qu'au clic, jamais au chargement de la page.
- La validation hors zone couverte reste celle de l'API (`location-out-of-area`, story 3) : la page ne connaît pas la boîte englobante.

**Never:**
- appel à l'API avec une saisie invalide ;
- recherche lancée automatiquement après la géolocalisation.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Champ vide | latitude vide | bouton inactif, « latitude requise » | aucun appel |
| Hors bornes | latitude `91` | « latitude entre -90 et 90 » | aucun appel |
| Virgule décimale | `51,499` | acceptée comme `51.499` | — |
| Texte | `abc` | « nombre décimal attendu » | aucun appel |
| Géolocalisation | position `51.49903, -0.11861` | champs `51.4990` et `-0.1186`, pas de recherche | — |
| Refus | permission refusée | « géolocalisation refusée, saisir les coordonnées » | saisie manuelle possible |
| Indisponible ou délai | position indisponible, 10 s dépassées | message correspondant | saisie manuelle possible |
| API absente | `navigator.geolocation` indéfini | bouton masqué ou inactif avec explication | — |

</frozen-after-approval>

## Code Map

- `frontend/src/app/recommendation/` -- formulaire de la story 1 : validateurs, messages par champ, bouton « Ma position ».
- `frontend/src/app/recommendation/` (nouveau fichier) -- service de géolocalisation enveloppant `navigator.geolocation`, injectable pour les tests.
- `readme.md` -- section « Page de recherche » : saisie et géolocalisation (le navigateur exige HTTPS, fourni par `edge`).

## Tasks & Acceptance

**Execution:**
- [ ] Validateurs et messages ; bouton inactif tant que la saisie est invalide.
- [ ] Service de géolocalisation et bouton « Ma position ».
- [ ] Tests Vitest : chaque ligne de la matrice, géolocalisation simulée.
- [ ] Readme.

**Acceptance Criteria:**
- Given une latitude `91`, when on regarde le formulaire, then le message de bornes s'affiche et aucune requête `/api/v1/recommendations` ne part.
- Given une géolocalisation simulée réussie, when on clique « Ma position », then les champs sont remplis à 4 décimales et aucune recherche n'est lancée ; and un refus simulé affiche son message.

## Spec Change Log

## Verification

**Commands:**
- `cd frontend && npm run test:ci` -- expected: tests verts
- PoC : « Ma position » dans un navigateur réel (permission accordée puis refusée) -- expected: champs remplis, puis message de refus
- PR : `gh pr checks` -- expected: tous verts, dont « Tests E2E »
