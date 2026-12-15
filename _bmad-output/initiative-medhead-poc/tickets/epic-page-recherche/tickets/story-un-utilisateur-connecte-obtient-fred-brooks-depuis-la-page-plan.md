---
title: "Un utilisateur connecté obtient Fred Brooks depuis la page"
type: feature
ticket: '1'
created: '2026-12-15'
status: ready-for-dev
baseline_revision: ''
route: full
route_source: pinned
risk: high
review: thorough
review_source: pinned
lenses_ran: []
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/initiative-medhead-poc/tickets/epic-page-recherche/epic-page-recherche.md'
  - '{project-root}/_bmad-output/initiative-medhead-plateforme/architecture-medhead-plateforme/architecture-medhead-plateforme.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** La page n'affiche que la liste des spécialités ; aucun utilisateur ne peut obtenir une recommandation depuis le navigateur, et la page n'a pas de connexion (epic R1, R3).

**Approach:** Parcours traceur. La page impose la connexion Keycloak par `angular-auth-oidc-client` (client `medhead-frontend`, Authorization Code + PKCE S256), avec retour sur la page. Elle présente un formulaire : spécialité, choisie dans la liste existante, puis latitude et longitude saisies. Elle appelle `POST /api/v1/recommendations` par le client généré, avec le jeton ajouté par l'intercepteur de la bibliothèque aux seuls appels `/api/`, et affiche le résultat. L'émetteur est déduit de l'origine de la page (`<origine>/auth/realms/medhead`) : l'image `frontend` reste la même quel que soit le port public (AD-11). Pas de gestion fine des erreurs (3.3), de validation ni de géolocalisation (3.4), ni de cycle de session (3.5) : un échec affiche un message générique unique.

## Boundaries & Constraints

**Always:**
- AD-10 : client public, PKCE S256, audience `medhead-api` portée par le jeton.
- AD-11 : la page passe par `edge`, même origine que l'API et Keycloak.
- AD-12 : client généré depuis le contrat ; coordonnées dans le corps, jamais dans une URL.
- Version exacte d'`angular-auth-oidc-client`, compatible avec Angular 22, vérifiée sur npm (22.0.3 au 2026-12-15).
- Le résultat montre le nom de l'hôpital, la distance en kilomètres arrondie à 0,1, les lits disponibles et, si `degraded`, la mention « distance estimée à vol d'oiseau ».
- `GET /api/v1/specialties` reste public et sans jeton.

**Never:**
- coordonnées ou recommandation écrites dans `localStorage`, `sessionStorage`, un cookie ou l'URL (R3) ;
- jeton envoyé à une autre origine que la page ;
- changement du realm, des clients ou de l'API ;
- visuel élaboré (frontière de l'epic).

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Arrivée sans session | `https://localhost/` | redirection vers la page de connexion du realm `medhead`, puis retour sur la page connectée | — |
| Fred Brooks | `dispatcher`, cardiologie, `51.4990`, `-0.1190` | « Hôpital Fred Brooks », distance, lits disponibles | — |
| Réponse dégradée | `degraded: true` | mention « distance estimée à vol d'oiseau » | — |
| Échec d'appel | toute erreur HTTP ou réseau | message générique, aucun résultat périmé affiché | détail des motifs en 3.3 |
| Spécialités | page connectée | la liste alimente le choix de spécialité | erreur de chargement déjà gérée |

</frozen-after-approval>

## Code Map

- `frontend/package.json` -- ajout d'`angular-auth-oidc-client` à version exacte.
- `frontend/src/app/app.config.ts` -- `provideAuth` (authority depuis `window.location.origin`, `clientId: medhead-frontend`, `redirectUrl` et `postLogoutRedirectUri` sur l'origine, `scope: openid`, `responseType: code`), intercepteur limité à `/api/`, `provideHttpClient` avec cet intercepteur.
- `frontend/src/app/app.ts` -- vérifie la session au démarrage (`checkAuth`), lance la connexion sinon ; affiche le formulaire une fois connecté.
- `frontend/src/app/specialties/` -- la liste existante devient la source du choix de spécialité (réutiliser `groupSpecialties` pour un `<select>` groupé).
- `frontend/src/app/recommendation/` (nouveau) -- formulaire, appel par `RecommendationsService`, affichage du résultat ; état par signal comme `SpecialtyList`.
- `infra/keycloak/medhead-realm.json` -- lecture seule : `redirectUris` `/*` relatif à `rootUrl`, `webOrigins` `+`, PKCE S256.
- `readme.md` -- section « Page de recherche » (connexion avec `dispatcher`, parcours).

## Tasks & Acceptance

**Execution:**
- [ ] Dépendance `angular-auth-oidc-client` épinglée ; configuration et intercepteur dans `app.config.ts`.
- [ ] Démarrage : session vérifiée, connexion lancée si absente, retour sur la page.
- [ ] Composant de recherche : spécialité, latitude, longitude, bouton « Rechercher » ; résultat ou message générique.
- [ ] Tests Vitest :
  - configuration (émetteur dérivé de l'origine) ;
  - intercepteur limité à `/api/` (pas de jeton sur une autre URL) ;
  - formulaire qui envoie spécialité et coordonnées dans le corps ;
  - affichage du résultat, mention `degraded`, message générique ;
  - rien d'écrit dans le stockage du navigateur.
- [ ] Readme, section « Page de recherche ».

**Acceptance Criteria:**
- Given la PoC démarrée, when `dispatcher` se connecte sur `https://localhost` puis demande la cardiologie à `51.4990, -0.1190`, then « Hôpital Fred Brooks » s'affiche avec sa distance et ses lits.
- Given la page, when on inspecte les requêtes, then le jeton n'accompagne que les appels `/api/` et les coordonnées ne figurent dans aucune URL ; and le stockage du navigateur ne contient ni coordonnée ni recommandation.
- Given la CI, when Tests Angular tourne, then les nouveaux tests Vitest passent.

## Spec Change Log

## Design Notes

L'émetteur dérivé de `window.location.origin` suit `MEDHEAD_PUBLIC_URL` sans reconstruire l'image, tant que la page est servie par `edge` : c'est la même URL publique que Keycloak écrit dans `iss`. Le stockage du jeton reste celui par défaut de la bibliothèque (`sessionStorage`) : R3 vise les données de l'urgence, pas le jeton. Une session expirée pendant le traceur provoque un échec générique ; le parcours propre est en 3.5.

## Verification

**Commands:**
- `cd frontend && npm ci && npm run test:ci && npm run build` -- expected: tests verts, build OK
- `docker compose --profile app up -d --build --wait` -- expected: services healthy
- Parcours sur la PoC (navigateur, ou Playwright local ad hoc) : connexion `dispatcher`, cardiologie, `51.4990, -0.1190` -- expected: Hôpital Fred Brooks affiché ; requêtes inspectées (jeton seulement vers `/api/`, aucune coordonnée en URL), stockage du navigateur sans coordonnée
- `./mvnw -B verify` -- expected: inchangé, vert
