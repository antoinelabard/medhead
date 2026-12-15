---
title: "La session suit la vie du jeton"
type: feature
ticket: '5'
created: '2026-12-15'
status: built
baseline_revision: '823f12e8c2bd90f480676bc69cc6b6309b914d69'
route: full
route_source: pinned
risk: medium
review: quick
review_source: pinned
lenses_ran: [quick]
review_loop_iteration: 0
followup_review_recommended: false
context:
  - '{project-root}/_bmad-output/initiative-medhead-poc/tickets/epic-page-recherche/epic-page-recherche.md'
  - '{project-root}/_bmad-output/initiative-medhead-plateforme/architecture-medhead-plateforme/architecture-medhead-plateforme.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Après le traceur, la page connecte l'utilisateur mais ne gère pas la suite. Elle n'offre pas de déconnexion, et un jeton expiré fait échouer la recherche. Rien n'indique qui est connecté (epic R3).

**Approach:**
- **Renouvellement :** le jeton est renouvelé en silence avant expiration par le jeton de rafraîchissement (`useRefreshToken`), sans iframe : c'est ce qui reste fiable quand le navigateur bloque les cookies tiers.
- **Session perdue :** si le jeton est expiré, refusé (401) ou impossible à renouveler, l'utilisateur est renvoyé vers la connexion, puis ramené sur la page.
- **En-tête :** il affiche le nom de l'utilisateur (`given_name` et `family_name`, sinon `preferred_username`) et un bouton « Se déconnecter ».
- **Déconnexion :** elle ferme la session Keycloak, retire la session locale et le formulaire, puis revient sur la page, qui redemande la connexion.

## Boundaries & Constraints

**Always:**
- AD-10 : client public `medhead-frontend`. Les réglages de session du realm restent ceux en place, avec leurs valeurs par défaut.
- Après une reconnexion, la page repart vide : aucune saisie n'est conservée entre deux sessions (epic R3).
- `post.logout.redirect.uris` du client couvre déjà le retour sur la page.

**Never:**
- renouvellement par iframe (`silentRenew` sans jeton de rafraîchissement) ;
- changement des durées de jeton ou des réglages du realm, sauf l'activation des jetons de rafraîchissement pour ce client si elle manque ;
- boucle de redirection : un échec de connexion répété affiche un message au lieu de relancer.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Connecté | session valide | nom de l'utilisateur et « Se déconnecter » affichés | — |
| Avant expiration | jeton proche de l'expiration | renouvelé en silence, la recherche fonctionne | échec du renouvellement : retour à la connexion |
| Jeton refusé | 401 sur `/api/` | retour à la connexion, puis page vide | — |
| Déconnexion | clic « Se déconnecter » | session Keycloak fermée, retour sur la page, connexion redemandée | — |
| Échec répété | erreur au retour de connexion (`error=` dans l'URL) | message « connexion impossible » et bouton pour réessayer | pas de boucle |

</frozen-after-approval>

## Code Map

- `frontend/src/app/app.config.ts` -- configuration de la story 1 : `silentRenew` et `useRefreshToken` activés ; `renewTimeBeforeTokenExpiresInSeconds` explicite.
- `frontend/src/app/app.ts` -- en-tête (nom, déconnexion), gestion du retour de connexion en erreur.
- `frontend/src/app/recommendation/` -- 401 → reconnexion (la story 3 l'a peut-être déjà fait : réutiliser, ne pas dupliquer).
- `infra/keycloak/medhead-realm.json` -- lecture : refresh tokens du client `medhead-frontend` (par défaut actifs ; ne modifier que s'ils sont désactivés).
- `readme.md` -- section « Page de recherche » : session, déconnexion.

## Tasks & Acceptance

**Execution:**
- [x] Renouvellement par jeton de rafraîchissement ; retour à la connexion quand il échoue.
- [x] En-tête : nom de l'utilisateur, « Se déconnecter » ; déconnexion Keycloak et retour sur la page.
- [x] Retour de connexion en erreur sans boucle.
- [x] Tests Vitest : configuration, en-tête, déconnexion, 401, retour en erreur.
- [x] Scénario E2E de déconnexion ajouté au job de la story 2.
- [x] Readme.

**Acceptance Criteria:**
- Given `dispatcher` connecté, when il clique « Se déconnecter », then la page redemande la connexion, en scénario E2E vert en CI.
- Given une session dont le jeton d'accès a expiré, when l'utilisateur lance une recherche, then le jeton est renouvelé ou l'utilisateur est renvoyé vers la connexion, jamais un échec muet (test Vitest, et vérification sur la PoC en laissant expirer le jeton).

## Spec Change Log

## Implementation Notes

- Implémenté par un sous-agent depuis le plan ; correctifs de revue appliqués dans la session principale.
- `frontend/src/app/session/session.ts` : un seul service pour la vie de la session — démarrage (`checkAuth`), retour de connexion en erreur, périmé ou rejoué → « Connexion impossible » + « Réessayer », paramètres retirés de l'URL (pas de rejeu au rechargement) ; Keycloak injoignable (`ConfigLoadingFailed`) → même message (report de la 3.1, défaut réel : la page restait sur « Connexion… ») ; session perdue (renouvellement refusé ou en échec, 401 sur `/api/`) → session locale et formulaire effacés, reconnexion ; garde anti-boucle `medhead.reconnecting` en `sessionStorage` (aucune donnée) ; déconnexion Keycloak et retour sur la page ; nom affiché.
- `app.config.ts` : `silentRenew` + `useRefreshToken`, renouvellement 30 s avant expiration, sans iframe ; intercepteur 401 limité à `/api/`. Realm inchangé (jetons de rafraîchissement actifs par défaut).
- E2E : `tests/e2e/login.ts` (connexion partagée), `logout.spec.ts` (nom affiché, déconnexion, connexion redemandée, plus de jeton, page vide après reconnexion).
- PoC : attente réelle de 320 s puis recherche → appel `refresh_token`, jeton changé, Fred Brooks trouvé ; `error=` et `code`/`state` rejoué → message, URL nettoyée, pas de boucle ; découverte Keycloak bloquée → message en 0,5 s ; 401 forcé → reconnexion sans mot de passe et page vide, 401 persistant → « Connexion impossible ».
- Report de la 3.1 « retour de connexion rejoué au rechargement » : vérifié réel et corrigé (URL nettoyée).

## Verification

**Commands:**
- `cd frontend && npm run test:ci` -- expected: tests verts
- PoC : connexion, attente au-delà de la durée du jeton d'accès, recherche -- expected: recherche réussie (renouvellement) ; déconnexion -- expected: connexion redemandée
- PR : `gh pr checks` -- expected: tous verts, dont « Tests E2E »

## Review Triage Log

### 2026-12-15 — Review pass
- verdicts: 2 findings — high 0, medium 1, low 1, false 0, maybe-false 0
- findings:
  - `[medium]` `[patch]` Renouvellement en échec réseau : la bibliothèque ne réessaie plus et la page reste « connectée » jusqu'au prochain 401 (saisie perdue) — abonnement à `SilentRenewFailed` → `lost()` (sans effet si la session est déjà perdue) ; test ajouté.
  - `[low]` `[patch]` Test « 401 sur une recherche » qui répond en fait au chargement des spécialités — renommé « 401 de l'API » (le cas POST est couvert par `session.spec.ts`).

## Auto Run Result

- **Changement** : la session suit la vie du jeton (renouvellement par jeton de rafraîchissement, reconnexion sur session perdue, en-tête nom + « Se déconnecter », retour de connexion en échec sans boucle, Keycloak injoignable signalé).
- **Fichiers** : `frontend/src/app/session/` (service et tests), `app.config.ts`, `app.ts`, `app.css`, leurs tests ; `tests/e2e/login.ts`, `logout.spec.ts`, `fred-brooks.spec.ts` ; `readme.md`.
- **Revue** : 2 correctifs (1 medium, 1 low), rien de différé ni rejeté. Revue de suivi : non.
- **Vérification** : `npm run test:ci` 88 tests, build OK, E2E local 5/5 après reconstruction, vérifications PoC ci-dessus.
- **Risques résiduels** : un renouvellement en échec coûte la saisie en cours (retour à la connexion, page vide, voulu par R3) ; la bibliothèque journalise une erreur non interceptée quand Keycloak est injoignable (la page la gère).
