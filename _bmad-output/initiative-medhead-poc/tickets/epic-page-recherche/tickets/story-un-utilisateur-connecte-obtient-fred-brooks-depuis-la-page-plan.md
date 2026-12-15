---
title: "Un utilisateur connecté obtient Fred Brooks depuis la page"
type: feature
ticket: '1'
created: '2026-12-15'
status: built
baseline_revision: 'cdd90baef31a934f4dd94418b5c5324cef2f5c9e'
route: full
route_source: pinned
risk: high
review: thorough
review_source: pinned
lenses_ran: [blind-hunter, edge-case-hunter, verification-gap, intent-alignment]
review_loop_iteration: 0
followup_review_recommended: false
deferred:
  - summary: >-
      Retour de connexion en échec : l'URL garde peut-être ?code=&state=, et « Rechargez la page » rejouerait le même échec.
    evidence: |-
      Non vérifié : savoir si angular-auth-oidc-client nettoie l'URL quand checkAuth échoue. Couvert par le plan 3.5 (échec répété : message et bouton pour réessayer, pas de boucle).
    location: >-
      frontend/src/app/app.ts
    severity: medium (unverified)
  - summary: >-
      Keycloak injoignable au moment d'authorize() : la page resterait sur « Connexion… » sans message.
    evidence: |-
      Non vérifié : authorize() avale-t-il l'échec de la découverte OIDC après un checkAuth réussi ? À trancher avec la story 3.5.
    location: >-
      frontend/src/app/app.ts
    severity: medium (unverified)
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
- [x] Dépendance `angular-auth-oidc-client` épinglée ; configuration et intercepteur dans `app.config.ts`.
- [x] Démarrage : session vérifiée, connexion lancée si absente, retour sur la page.
- [x] Composant de recherche : spécialité, latitude, longitude, bouton « Rechercher » ; résultat ou message générique.
- [x] Tests Vitest :
  - configuration (émetteur dérivé de l'origine) ;
  - intercepteur limité à `/api/` (pas de jeton sur une autre URL) ;
  - formulaire qui envoie spécialité et coordonnées dans le corps ;
  - affichage du résultat, mention `degraded`, message générique ;
  - rien d'écrit dans le stockage du navigateur.
- [x] Readme, section « Page de recherche ».

**Acceptance Criteria:**
- Given la PoC démarrée, when `dispatcher` se connecte sur `https://localhost` puis demande la cardiologie à `51.4990, -0.1190`, then « Hôpital Fred Brooks » s'affiche avec sa distance et ses lits.
- Given la page, when on inspecte les requêtes, then le jeton n'accompagne que les appels `/api/` et les coordonnées ne figurent dans aucune URL ; and le stockage du navigateur ne contient ni coordonnée ni recommandation.
- Given la CI, when Tests Angular tourne, then les nouveaux tests Vitest passent.

## Spec Change Log

## Design Notes

L'émetteur dérivé de `window.location.origin` suit `MEDHEAD_PUBLIC_URL` sans reconstruire l'image, tant que la page est servie par `edge` : c'est la même URL publique que Keycloak écrit dans `iss`. Le stockage du jeton reste celui par défaut de la bibliothèque (`sessionStorage`) : R3 vise les données de l'urgence, pas le jeton. Une session expirée pendant le traceur provoque un échec générique ; le parcours propre est en 3.5.

## Implementation Notes

- Implémenté par un sous-agent depuis le plan, vérifié et corrigé dans la session principale.
- `angular-auth-oidc-client` 22.0.3 (dernière version npm, peer Angular >= 20) ; `authConfig(origin)` ; `provideRouter([])` ajouté : la bibliothèque revient sur la page par le routeur (hors carte du code, nécessaire).
- `App` : `checkAuth`, connexion lancée sans session, message sans relance quand le retour de connexion échoue (pas de boucle).
- `SpecialtyList` devient un `<select>` groupé (`model` `selected`) ; `RecommendationSearch` : formulaire en `method="post"`, appel par le client généré, résultat (nom, km arrondis, lits, `degraded`, réservation non demandée), message générique.
- La liste des spécialités se charge après la connexion et porte le jeton (appel sous `/api/`) : lecture C1 de « reste public » (l'API ne change pas).
- PoC (images reconstruites, Playwright 1.66.0 ponctuel en conteneur) : connexion `dispatcher` par la vraie page Keycloak, cardiologie `51.4990, -0.1190` → « Hôpital Fred Brooks », distance, lits ; corps `{"specialty":"cardiology","latitude":51.499,"longitude":-0.119}` ; aucune coordonnée en URL ni en stockage (`sessionStorage` : seule l'entrée de session `0-medhead-frontend`) ; jeton vers `/api/v1/specialties`, `/api/v1/recommendations` et `userinfo` de Keycloak (même origine, appel de la bibliothèque).
- Constats de PoC hors story : premier appel marqué `degraded` (OSRM à froid, report connu de l'epic recommandation) ; lits de cardiologie épuisés après des recherches répétées (réponse 422 `no-bed-available`, message générique jusqu'à la 3.3) — le registre redémarré les rétablit. Le job E2E (3.2) part d'une pile neuve.

## Verification

**Commands:**
- `cd frontend && npm ci && npm run test:ci && npm run build` -- expected: tests verts, build OK
- `docker compose --profile app up -d --build --wait` -- expected: services healthy
- Parcours sur la PoC (navigateur, ou Playwright local ad hoc) : connexion `dispatcher`, cardiologie, `51.4990, -0.1190` -- expected: Hôpital Fred Brooks affiché ; requêtes inspectées (jeton seulement vers `/api/`, aucune coordonnée en URL), stockage du navigateur sans coordonnée
- `./mvnw -B verify` -- expected: inchangé, vert

## Review Triage Log

### 2026-12-15 — Review pass
- verdicts: 22 findings — high 0, medium 1, low 7, false 4, maybe-false 2 ; 8 rejetés hors périmètre (intent : validation 3.4, erreurs 3.3, session 3.5)
- findings:
  - `[medium]` `[patch]` (verification-gap) Câblage réel d'`appConfig` (intercepteur, `provideAuth`, routeur) non testé — test `appConfig` sur les vrais providers : jeton ajouté à `/api/v1/recommendations`, `OidcSecurityService` et `Router` injectables ; vérifié qu'il échoue sans `authInterceptor()`.
  - `[low]` `[patch]` (verification-gap) État de chargement non testé — test : résultat précédent masqué, « Recherche en cours… », bouton désactivé.
  - `[low]` `[reject]` (blind) Champs vides envoyés en 0,0 — validation exclue par l'intent (story 3.4) ; l'API répond `location-out-of-area`, pas un mauvais hôpital.
  - `[low]` `[patch]` (blind) Formulaire sans `method` : un envoi natif mettrait la saisie dans l'URL — `method="post"` et test.
  - `[low]` `[reject]` (blind) Ni renouvellement ni déconnexion — exclus par l'intent (story 3.5).
  - `[low]` `[reject]` (blind) 401 traité comme les autres échecs — exclu par l'intent (stories 3.3, 3.5).
  - `[maybe-false]` `[defer]` (blind) Retour de connexion en échec rejoué au rechargement — à vérifier : nettoyage de l'URL par la bibliothèque ; plan 3.5 (échec répété).
  - `[low]` `[patch]` (blind) Readme : « reste sur Connexion… » en développement probablement faux — reformulé : la connexion n'aboutit pas sur ce port.
  - `[low]` `[reject]` (blind) Test de l'intercepteur lié au format de stockage interne — le test `appConfig` ajouté couvre le câblage réel ; réécrire sans stub ajouterait de la complexité.
  - `[false]` `[reject]` (blind) Test stockage/URL au niveau composant seulement — la page entière a été vérifiée dans un vrai navigateur sur la PoC (Implementation Notes) ; E2E en 3.2.
  - `[low]` `[patch]` (blind) Chargement et résultat non annoncés aux technologies d'assistance — `role="status"` et `aria-live="polite"`.
  - `[low]` `[reject]` (blind) Résultat affiché qui ne correspond plus au formulaire modifié — non demandé par l'intent ; ajouterait un état « périmé ».
  - `[low]` `[patch]` (blind) Chargement non testé — même correctif que le 2e constat.
  - `[false]` `[reject]` (blind) Lockfile et plan absents du diff — exclus volontairement du diff de revue ; présents dans le commit.
  - `[false]` `[reject]` (intent-alignment) Tests au niveau composant, pas sur le système — parcours système vérifié sur la PoC ; scénario automatisé par la story 3.2.
  - `[low]` `[reject]` (intent-alignment) La liste des spécialités porte le jeton — lecture C1 retenue (API publique inchangée), consignée en Implementation Notes ; jeton expiré traité en 3.5.
  - `[maybe-false]` `[defer]` (edge-case) Retour de connexion avec `code`/`state` périmés — même racine que le 7e constat ; différé vers 3.5.
  - `[maybe-false]` `[defer]` (edge-case) Keycloak injoignable pendant `authorize()` — à vérifier avec 3.5 ; différé.
  - `[low]` `[reject]` (edge-case) Coordonnée vide ou non numérique — story 3.4.
  - `[low]` `[reject]` (edge-case) Aucune spécialité choisie — story 3.4.
  - `[low]` `[patch]` (edge-case) Réservation `not-requested` non signalée — mention « aucune réservation de lit n'a pu être demandée » et test.
  - `[false]` `[reject]` (edge-case) PKCE S256 non testé — imposé par le realm (`pkce.code.challenge.method: S256`) : une autre méthode ferait échouer la connexion vérifiée sur la PoC.

## Auto Run Result

- **Changement** : la page impose la connexion Keycloak (PKCE) et permet d'obtenir la recommandation : spécialité, coordonnées, résultat (nom, distance, lits, estimation à vol d'oiseau, réservation non demandée).
- **Fichiers** : `frontend/package.json` et `package-lock.json` (bibliothèque OIDC) ; `app.config.ts` (configuration, intercepteur, routeur) ; `app.ts` (session au démarrage) ; `specialties/specialty-list.ts` (choix en liste) ; `recommendation/recommendation-search.ts` (formulaire et résultat) ; leurs tests ; `readme.md` (Page de recherche, démarrage, développement).
- **Revue** : 7 correctifs (1 medium, 6 low), 2 éléments différés vers 3.5 (non vérifiés), 13 rejets motivés (journal ci-dessus). Revue de suivi : non (un seul medium corrigé).
- **Vérification** : `npm run test:ci` 28 tests verts, `npm run build` OK, image `frontend` reconstruite, parcours PoC dans Chromium (Playwright 1.66.0) vert avant et après correctifs ; test de câblage prouvé par mutation (échec sans intercepteur).
- **Risques résiduels** : les deux éléments différés ; jeton de 5 min sans renouvellement jusqu'à la 3.5 (message générique, recharger reconnecte).
