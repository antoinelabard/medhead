---
epic: epic-page-recherche
date: 2026-12-15
verdict: accepted-with-open-items
criteria: declared
headless: false
---

# Rétrospective — epic-page-recherche

## Epic summary

Epic « Une page Angular obtient la recommandation et l'affiche » (R1–R4, `Done when` déclarés). Premier epic construit **à la chaîne** par l'agent : plans approuvés d'avance (PR #33), stories enchaînées avec auto-merge vers `develop`, point d'étape humain après la story 3.2.

| Ticket | Titre | Statut | PR | Revue |
| --- | --- | --- | --- | --- |
| 3.1 | Un utilisateur connecté obtient Fred Brooks depuis la page | built | #34 (auto-merge) | approfondie, 4 lentilles |
| 3.2 | Le scénario Fred Brooks passe en E2E Playwright dans la CI | built | #35 (merge humain, règle d'arrêt ruleset) | approfondie, 4 lentilles |
| 3.4 | Coordonnées validées ou prises par la géolocalisation | built | #36 (auto-merge) | rapide |
| 3.5 | La session suit la vie du jeton | built | #37 (auto-merge) | rapide |
| 3.3 | Le motif s'affiche quand aucun hôpital ne convient | built | #38 (auto-merge) | rapide |
| 3.6 | Refactor sweep | built | #39 (auto-merge) | rapide |

Les six tickets sont à `built` (aucun `pending_tickets`) ; la clôture (`done`) revient à Sofia sur confirmation de l'utilisateur.

Points d'attention demandés par l'utilisateur avant l'analyse : la méthode à la chaîne, les frontières entre stories, la sécurité de la page.

### Plages par plan (baselines ordonnées)

| Ticket | Plage | Commits hors merge |
| --- | --- | --- |
| 3.1 | `cdd90ba..8326cb2` | 1 (`00dd3d4`) |
| 3.2 | `8326cb2..9e75678` | 1 |
| 3.4 | `9e75678..823f12e` | 1 |
| 3.5 | `823f12e..b0d041d` | 1 |
| 3.3 | `b0d041d..26e2578` | 1 |
| 3.6 | `26e2578..aaa55ee` (fin inférée : merge de la PR #39) | 1 |

### Inventaire des preuves

- Lus : fichier d'epic, `tickets.toml`, les six plans (Intent figé, Implementation Notes, Review Triage Log, Auto Run Result, `deferred`), `deferred-work.md`, readme (« Construction d'un epic par l'agent »), PR #33 à #39, exécutions CI des PR et de `develop`, rétrospectives précédentes (recommandation, socle).
- Diff de l'epic : `git diff cdd90ba..aaa55ee` hors lockfiles et `_bmad-output` (113 Ko), relu par trois lentilles (adversariale, cas limites, lacunes de vérification), pondérées sur les frontières entre stories et la sécurité.
- Journaux de session : la conversation de l'agent couvre toute la chaîne ; pas de journal séparé par story.
- Aucun dossier de run ni companion autre que l'architecture (consultée pour AD-10, 11, 12, 17).

## Findings

Chaque constat a été revérifié à sa source avant d'être retenu. Disposition : **corriger** (action), **différer** (consigné), **accepter** (écart assumé).

### Sécurité de la page (R3)

- **S1 — Le mot de passe de `dispatcher` peut finir dans un artefact public.** `tests/e2e/login.ts` remplit `#password` ; `playwright.config.ts` garde la trace en cas d'échec (`trace: 'retain-on-failure'`) ; `ci.yml` publie `playwright-report/` en artefact `e2e-test-reports`. Une trace Playwright enregistre la valeur de `fill()`, et le dépôt est **public** : un E2E rouge expose le mot de passe généré pour l'exécution. `::add-mask::` ne masque que les journaux, pas les artefacts ; le readme et le commentaire du job (« masqués ») en disent trop. Portée limitée : secret propre à l'exécution, pile détruite en fin de job. Les journaux Compose publiés en échec ont la même limite (aucun service ne journalise les secrets à notre connaissance, non vérifié). — **corriger**.
- **S2 — Jeton de rafraîchissement en `sessionStorage`, sans CSP ni rotation.** La bibliothèque garde `authnResult.refresh_token` en `sessionStorage` (défaut) ; `edge` n'envoie pas de `Content-Security-Policy` (`infra/edge/nginx.conf`) ; le realm n'active pas la rotation (`revokeRefreshToken` absent). Une XSS sur l'origine lirait un jeton réutilisable. R3 vise les données de l'urgence (choix consigné au plan 3.1, Design Notes), pas le jeton. — **différer** vers la fondation « production-ready » (CSP d'`edge`, rotation des jetons) ; voir aussi Decision records.
- **S3 — Vérifié et propre** (sondage navigateur, voir Behavior verification) : jeton envoyé seulement à `/api/` et au `userinfo` de Keycloak, même origine ; aucune coordonnée ni recommandation dans l'URL, le stockage ou les cookies, connecté, après déconnexion et après reconnexion ; formulaire vide après reconnexion ; coordonnées seulement dans le corps du POST.

### Frontières entre stories

- **F1 (3.4 ↔ 3.3) — Un résultat ou un refus reste affiché quand la saisie change.** `state` n'est remis à zéro que dans `search()` (`recommendation-search.ts`) ; changer la spécialité, les coordonnées ou cliquer « Ma position » laisse l'hôpital (ou « Position hors de la zone couverte ») précédent à côté de coordonnées qui ne sont plus les siennes. Relevé en revue de la 3.1 et rejeté alors (« non demandé ») ; il a pris du poids avec « Ma position ». — **corriger** (petite story ou correctif).
- **F2 (3.4) — « Ma position » écrase une saisie faite pendant l'attente** (jusqu'à 10 s ; seuls les boutons sont inactifs). — **corriger** avec F1.
- **F3 (3.3 ↔ 3.5) — Un 403 (utilisateur sans le rôle `emergency-dispatcher`) affiche « Service indisponible, réessayer. ».** `search-failure.ts` ne lit que 401 et 422 ; `Session` traite le 403 comme une session valide. L'utilisateur réessaie sans fin. La matrice de la 3.3 ne nommait pas le 403. — **corriger** (message « accès refusé »).
- **F4 (specialty-list ↔ 3.4) — Liste des spécialités en échec : le formulaire dit « spécialité requise »** alors que la cause est l'API ; seul un rechargement en sort. — **différer** (faible).
- **F5 (3.5) — Renouvellement en échec quand Keycloak est injoignable : `lost()` renvoie vers Keycloak** et l'utilisateur atterrit sur une erreur 502/504 d'`edge` au lieu de « Connexion impossible ». Le correctif de revue de la 3.5 (`SilentRenewFailed` → `lost()`) a choisi la reconnexion immédiate ; le cas Keycloak coupé n'a pas été revu. — **différer** (faible, PoC).
- **F6 (3.5) — Le drapeau `medhead.reconnecting` peut survivre** à un échec réseau après reconnexion et n'est pas effacé par la déconnexion : une expiration bien plus tard finit sur « Connexion impossible » au lieu d'une reconnexion silencieuse. Pas de donnée dedans. — **différer** (faible).
- **F7 (3.1 ↔ AD-11) — « Même image pour toute URL publique » ne vaut que si la page est ouverte à `MEDHEAD_PUBLIC_URL`** : l'émetteur vient de `window.location.origin`, celui de Keycloak de `KC_HOSTNAME`. Sur un autre hôte, la bibliothèque rejette l'émetteur et la page affiche proprement « Connexion impossible ». — **corriger** le commentaire de `app.config.ts` et la ligne du readme.
- **F8 (3.1 ↔ 3.5) — Pas de reste du câblage du traceur**, pas de double traitement du 401 ; seule duplication : `API_ROUTES = [API_PREFIX]` et son commentaire répété (`app.config.ts`, `session.ts`). — **accepter** (cosmétique).
- **F9 (3.2 ↔ E2E suivants) — Marge de données fragile.** Fred Brooks a 2 lits ; une seule spec en réserve un. Le `compose.yaml` signale aussi que `recommendation-service` peut se déclarer prêt avec une copie locale vide (relais d'outbox asynchrone) : avec `retries: 0`, un 422 ferait échouer la CI. Non observé (aucune relance sur 12 exécutions). — **différer** ; à réévaluer au premier rouge non compris.

### Lacunes de vérification

- **V1 — Retirer `sessionInterceptor` du câblage ne casserait aucun test** : seul `app.config.ts` l'enregistre, et les tests l'ajoutent eux-mêmes ; aucun E2E ne provoque de 401. — **corriger** (même test de câblage que celui de la 3.1 pour l'intercepteur de la bibliothèque).
- **V2 — La garde de réentrée de `lost()` repose sur l'ordre des lignes** (statut changé avant `logoffLocal()`, qui republie `isAuthenticated: false`) ; les tests simulent `logoffLocal` par un `vi.fn()`. — **différer** (test à ajouter avec V1).
- **V3 — Renouvellement par jeton de rafraîchissement : vérifié une fois à la main** (attente réelle de 320 s sur la PoC, plan 3.5), jamais automatisé. — **accepter** (coût d'un test de 5 min en CI).
- **V4 — Chemins R2/R3 vérifiés seulement par simulation** : 401 puis reconnexion, arrêt de boucle, retour en échec, Keycloak injoignable, géolocalisation, service indisponible. L'E2E couvre le parcours nominal, « aucun hôpital », la déconnexion et la fumée. — **accepter** (les cas reproduits à la main sont consignés dans les plans 3.3 à 3.5).
- **V5 — Contrôles de stockage E2E étroits** : `logout.spec.ts` ne vérifie que `authzData` ; rien n'affirme que `?code=&state=` disparaît de l'URL après connexion. — **différer** (faible).
- **V6 — Prettier non appliqué en CI** ; `tests/e2e/` n'épingle pas `prettier` (la commande du plan 3.6 résout la version que `npx` trouve). — **différer**.

### Vues agrégées

- **Croissance** (`git_evidence.py`, plage complète) : `recommendation-search.spec.ts` +529, `session.spec.ts` +315, `recommendation-search.ts` +251 (277 lignes avant le balayage, 251 après extraction de `coordinates.ts`), `session.ts` +196, `ci.yml` +122. Aucun fichier de production au-delà de 260 lignes : pas de classe-dieu ; le spec de recherche (529 lignes, trois blocs `describe` avec chacun leur TestBed et leurs aides) est le candidat au prochain balayage.
- **Duplication et divergence de motifs** : trois mécanismes de messages (`search-failure.ts`, `POSITION_FAILURES` dans le composant, chaînes de `coordinates.ts`, plus des littéraux dans les gabarits) avec casse et ponctuation hétérogènes ; trois styles d'accès au navigateur (`window` global, `inject(DOCUMENT)`, `navigator` global) ; faux `OidcSecurityService` écrit deux fois (`app.spec.ts`, `session.spec.ts`) ; étapes de recherche E2E copiées entre `fred-brooks.spec.ts` et `no-hospital.spec.ts` ; `SpecialtyList` s'abonne sans nettoyage quand `RecommendationSearch` utilise `DestroyRef`. — **différer** au balayage suivant (aucun défaut observable).
- **Architecture** : la page reste à plat (`app/`, `recommendation/`, `session/`, `specialties/`, client généré) ; aucune dépendance nouvelle hors `angular-auth-oidc-client` et `@playwright/test`, versions exactes.

### Réconciliation spec ↔ réalisé

- R1 à R4, contraintes et trois `Done when` : **atteints** (preuves dans Acceptance verdict).
- **Réinterprétations assumées** : jeton en `sessionStorage` (R3 vise l'urgence, plan 3.1) ; la liste des spécialités porte le jeton (lecture C1 de « reste public », plan 3.1) ; 401 de la 3.3 traité par l'intercepteur de la 3.5 (ordre de construction 3.4, 3.5, 3.3). — **accepter**, consignés.
- **Ajouts non spécifiés** (tous consignés dans les plans) : mention « aucune réservation de lit n'a pu être demandée », spécialité requise, `/auth/admin/` en 404, assertions URL/stockage/cookies, gestion de `ConfigLoadingFailed` et `SilentRenewFailed`, état « Déconnexion… », repli « Demande refusée » + `title`. — **accepter**.
- **Action 3 de la rétrospective du socle, en partie** : le job vérifie les ports publiés et `/actuator` en 404, mais pas le `GET /api/v1/specialties` anonyme demandé. — **différer** (la page l'appelle désormais avec jeton ; un appel anonyme en fumée reste utile pour la frontière publique).
- **Contrainte Playwright** : version exacte épinglée ; la vérification de la page de releases ne laisse qu'une phrase dans le plan 3.2. — **accepter**.

### Méthode à la chaîne

- **M1 — Le contrôle de l'exécution `develop` avant la story suivante n'a pas toujours précédé la suite.** PR #38 (3.3) ouverte à 12:08:48Z, exécution `develop` de la 3.5 (`49535683111`) finie à 12:10:06Z ; même cas pour la 3.6 après la 3.3. Les deux exécutions étaient vertes et contrôlées ensuite, mais l'ordre de la règle n'a pas été tenu. — **leçon** : attendre la fin de l'exécution `develop` avant d'ouvrir la PR suivante (le code de la story peut être écrit en parallèle).
- **M2 — La règle d'arrêt « sécurité » n'a pas été appliquée aux stories qui touchent l'authentification** (3.1 : connexion OIDC et intercepteur ; 3.5 : renouvellement, 401, déconnexion), auto-mergées. L'agent a lu leur contenu comme prévu par leurs plans approuvés ; la règle ne dit pas si un plan approuvé qui touche la sécurité vaut accord. — **question ouverte** pour l'utilisateur ; préciser la règle du readme.
- **M3 — Écart à une consigne de sécurité non traité en règle d'arrêt** : le sous-agent de la 3.2 a lu le mot de passe de `dispatcher` dans l'environnement du conteneur Keycloak malgré la consigne contraire (valeur temporaire, jamais affichée) ; signalé à l'utilisateur au point d'étape et consigné au plan 3.2, absent du corps de la PR #35. — **leçon** : la consigne « ne jamais lire de secret dans un conteneur » doit figurer dans le prompt de chaque sous-agent (fait à partir de la 3.5).
- **M4 — Comptes de revue faux dans deux plans** : 3.1 annonce 13 rejets (12 au journal), 3.2 annonce 11 correctifs et 4 rejets (9 et 6 au journal). — **corriger** (les plans font foi pour l'audit).
- **M5 — Ce qui a marché** : profondeur de revue conforme aux plans dans les six stories ; aucune relance de CI (12 exécutions, toutes vertes au premier essai) ; l'essai rouge volontaire de la 3.2 a prouvé que le job sait échouer (`49523782738`) ; la règle d'arrêt ruleset a tenu (PR #35 sans auto-merge, ruleset appliqué par l'utilisateur) ; les deux reports de la 3.1 étaient de vrais défauts, corrigés et prouvés en 3.5. Les revues approfondies ont trouvé l'essentiel des correctifs (16 sur 21), dont un test de câblage prouvé par mutation.
- **M6 — Traçabilité des merges** : `mergedBy` vaut le compte de l'utilisateur pour les six PR (l'agent agit avec son jeton) ; seul `autoMergeRequest` distingue un merge humain. — **accepter**, à savoir pour l'audit.

## Behavior verification

Sur la PoC reconstruite depuis `develop` (`aaa55ee`), Chromium (Playwright 1.66.0) :

- suite E2E complète : **6/6 vertes** (Fred Brooks, aucun hôpital, déconnexion, fumée ×3) ;
- sondage de sécurité (script ponctuel) : jeton envoyé seulement à `/api/v1/specialties`, `/api/v1/recommendations` et au `userinfo` de Keycloak (même origine) ; aucune coordonnée dans une URL ; stockage et cookies sans donnée d'urgence, connecté, après déconnexion et après reconnexion (seule la clé de session de la bibliothèque, cookies Keycloak limités à `/auth/realms/medhead/`) ; champs vides et aucun résultat après reconnexion ;
- refus : cardiologie après épuisement des lits → « Aucun hôpital disponible / Motif : aucun lit disponible » ; `vascular-surgery` → « … aucun hôpital ne propose cette spécialité » ;
- CI : les six exécutions de PR et les six exécutions de `develop` après merge sont vertes, sans relance.

Non exercé ici : expiration réelle du jeton (vérifiée en 3.5), 403, Keycloak coupé pendant un renouvellement.

## Previous-retro follow-through

Rétrospective précédente : `epic-recommandation-hopital-retrospective.md`, section Action items.

- F5 (journaux OSRM sans coordonnées) — **fait**, PR #24.
- F8 (console d'administration Keycloak) — **fait**, PR #25 ; désormais testé en fumée (`tests/e2e/smoke.spec.ts`, `/auth/admin/` en 404).
- F7 (readme, dépannage) — **fait**, PR #24.
- F3 (reformuler R2 et AD-5 sur la réservation « non demandée ») — **non fait** : `epic-recommandation-hopital.md` R2 et l'architecture AD-5 inchangés.
- F6 (reformuler R7) — **non fait** : ligne inchangée.
- Reports vers l'epic tenue en charge (F9, F12, F14, F17, F4) — **aucune preuve trouvée** : ni dans `deferred-work.md` ni dans `epic-tenue-en-charge.md`.
- F7 (fond), F11, F13, F15, F2, F1, F16 — **aucune preuve trouvée**.
- L4 (le balayage lit les Design Notes des plans) — **appliqué** : le plan 3.6 reprend et reporte explicitement le cache prévu au plan 3.2.
- L2 (résolution seulement avec preuve) — **appliqué** : résolutions de la 3.6 adossées aux reproductions du plan 3.5.
- L3 (piège Flyway) — **aucune preuve trouvée** (pas de consigne d'agent dans le dépôt ; aucune migration touchée).
- L1, L5 — **appliqués** : aucune CI rouge récurrente ; point d'étape en milieu d'epic intégré à la méthode.

Rétrospective du socle, éléments routés ici : action 3 (fumée Compose en CI) **faite en partie** (voir Réconciliation) ; F4 (épingler Playwright) **fait**.

## Action items

Propositions ; l'utilisateur décide de ce qui s'exécute (correctifs par le cycle de build, reformulations de tickets par Sofia).

1. **S1** — ne plus exposer le mot de passe E2E : trace sans la saisie du mot de passe (connexion hors trace, ou `trace: 'off'` pour l'étape de connexion), et corriger « masqués » dans le readme et `ci.yml`. Propriétaire : agent (story ou correctif).
2. **F1 + F2** — effacer le résultat ou le refus quand la saisie change ; « Ma position » n'écrase pas une saisie faite pendant l'attente. Propriétaire : agent.
3. **F3** — message dédié pour un 403 (« accès refusé : rôle manquant »). Propriétaire : agent.
4. **V1 + V2** — test de câblage de `sessionInterceptor` sur les vrais providers ; test de réentrée de `lost()` avec un `logoffLocal` qui republie. Propriétaire : agent.
5. **F7** — corriger le commentaire de `app.config.ts` et le readme : la même image vaut pour toute valeur de `MEDHEAD_PUBLIC_URL`, à condition d'ouvrir la page à cette URL. Propriétaire : agent.
6. **M4** — corriger les totaux des Auto Run Result des plans 3.1 et 3.2 (et de la PR #35 en commentaire si utile). Propriétaire : agent.
7. **M1, M3 (leçons de méthode)** — readme « Construction d'un epic par l'agent » : attendre la fin de l'exécution `develop` avant d'ouvrir la PR suivante ; consigne « aucun secret lu dans un conteneur » dans chaque prompt de sous-agent. Propriétaire : agent, après accord.
8. **M2 (tranché par l'utilisateur le 2026-12-15 : le plan approuvé suffit)** — préciser dans le readme que la règle d'arrêt « sécurité » vise la sécurité touchée hors du plan approuvé. Propriétaire : agent.
9. **Différés à consigner dans `deferred-work.md`** : S2 (CSP, rotation des jetons), F4, F5, F6, F9, V5, V6, fumée anonyme de `/api/v1/specialties`, divergences de motifs (vue agrégée). Propriétaire : agent.
10. **Report de la rétrospective précédente** — F3/F6 (reformulations R2, R7, AD-5) et reports vers l'epic tenue en charge toujours sans trace : à reprendre avec Sofia avant de découper l'epic tenue en charge. Propriétaire : utilisateur avec Sofia.

## Decision records

Aucun fichier `adr-*.md` dans le dépôt.

- **Proposé — jetons de session dans le `sessionStorage` du navigateur** (plan 3.1, Design Notes ; commit `00dd3d4` ; renouvellement par jeton de rafraîchissement ajouté par le plan 3.5, commit du merge `b0d041d`). Difficile à revenir (stockage, renouvellement, déconnexion en dépendent), surprenant sans contexte au vu de R3, fruit d'un arbitrage (défaut de la bibliothèque, survit au rechargement de l'onglet, effacé à la fermeture ; R3 vise les données de l'urgence). Statut : **approuvé** par l'utilisateur le 2026-12-15, écrit dans `docs/decisions/adr-les-jetons-de-session-de-la-page-restent-dans-le-sessionstorage.md`.
- Les autres décisions (bibliothèque OIDC, job E2E sur pile Compose neuve, `tests/e2e/`) sont déjà consignées comme décisions datées du fichier d'epic : pas d'ADR proposé.

## Acceptance verdict

**Machine : accepted-with-open-items** (critères déclarés).

- R1 : page servie par `edge`, spécialité, coordonnées ou « Ma position », résultat avec nom, distance, lits et mention `degraded` ; Fred Brooks en E2E (`fred-brooks.spec.ts`, exécution `49539349556`).
- R2 : motifs par type et raison (`search-failure.ts`), coordonnée invalide signalée avant appel (`coordinates.ts`), API indisponible explicite ; « aucun hôpital » en E2E (`no-hospital.spec.ts`).
- R3 : Authorization Code + PKCE S256, client `medhead-frontend` ; sans session, retour à la connexion ; rien de l'urgence conservé (E2E et sondage navigateur).
- R4 : Vitest (102 tests) et Playwright (6 tests) en CI, rapports publiés ; « Tests E2E » requis par le ruleset.
- `Done when` : les trois lignes atteintes (exécutions `49523791411`, `49539349556`).
- Ouverts : S1 (mot de passe dans un artefact public en cas d'échec), F1–F3, V1, et les différés listés ; aucun ne contredit un critère.

**Verdict humain (2026-12-15) : accepted-with-open-items**, conforme au verdict machine. Les points ouverts suivent les Action items ou sont consignés dans `deferred-work.md`.

## Open questions

- M2 : tranché (le plan approuvé suffit), voir action 8.
- Publication des images sans attendre les E2E (`deferred-work.md`, story 3.2) : toujours en attente de décision.
- S1 : corriger avant la clôture de l'epic, ou dans la première story de l'epic suivant ?
