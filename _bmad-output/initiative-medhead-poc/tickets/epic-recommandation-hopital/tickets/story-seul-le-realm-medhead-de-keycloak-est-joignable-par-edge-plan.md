---
title: "Seul le realm medhead de Keycloak est joignable par edge"
type: fix
ticket: '11'
created: '2026-12-14'
status: built
baseline_revision: 'e9f9106382ebfc2de6b94089196b6441d3862d60'
route: full
route_source: auto
risk: medium
review: quick
review_source: pinned
lenses_ran: [quick]
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/initiative-medhead-poc/tickets/epic-recommandation-hopital/epic-recommandation-hopital-retrospective.md'
  - '{project-root}/_bmad-output/initiative-medhead-plateforme/architecture-medhead-plateforme/architecture-medhead-plateforme.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** `edge` transmet tout `/auth/` à Keycloak : la console d'administration et le realm `master` répondent 200 sur le seul port publié, et le realm `medhead` n'a aucune protection contre les essais de mots de passe répétés (rétrospective, F8).

**Approach:** `edge` ne transmet plus que `/auth/realms/medhead/` et `/auth/resources/` (pages de connexion et leurs ressources) ; tout autre chemin sous `/auth/` répond 404. Le realm `medhead` active la protection contre la force brute avec verrouillage temporaire. Test Testcontainers sur le realm versionné ; routage d'`edge` vérifié sur la PoC.

## Boundaries & Constraints

**Always:** AD-10, AD-11 (Keycloak servi sous `/auth`, émetteur public inchangé). Propres à cette story :
- protection : `bruteForceProtected: true`, verrouillage temporaire (jamais permanent) après 5 échecs, attente de 60 s qui croît jusqu'à 15 min au plus ;
- émetteur, JWKS, jetons `client_credentials` et `GET /api/v1/specialties` inchangés ;
- AD-11 dit « `/auth/` vers Keycloak » : la restriction aux chemins du realm `medhead` en est un sous-ensemble ; la reformulation d'AD-11 est proposée en note, sans modifier l'architecture ici.

**Never:** compte d'administration Keycloak dans Compose ; port Keycloak publié sur l'hôte ; changement des clients, rôles ou utilisateurs du realm ; verrouillage permanent.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Console d'administration | `GET https://localhost/auth/admin/master/console/` | 404 | — |
| Realm master | `GET https://localhost/auth/realms/master/...` | 404 | — |
| Realm medhead | découverte OIDC, jeton, page de connexion | 200 comme avant ; ressources de la page servies | — |
| Préfixe voisin | `/auth/realms/medhead-x/` | 404 | — |
| Mots de passe erronés | 5 échecs pour un utilisateur | compte verrouillé : le bon mot de passe est refusé | verrouillage levé après l'attente |

</frozen-after-approval>

## Code Map

- `infra/edge/nginx.conf` -- `location /auth/` unique vers `keycloak:8080` : remplacer par deux `location ^~` (realm `medhead`, ressources) et un 404 pour le reste de `/auth/` ; en-tête de fichier à jour.
- `infra/keycloak/medhead-realm.json` -- réglages du realm (pas de `bruteForceProtected`).
- `services/recommendation-service/src/test/.../support/KeycloakSupport.java` -- Keycloak de test sur le realm versionné, API d'administration (création de clients), `passwordGrantStatus`.
- `.../adapters/in/web/KeycloakAuthenticationTest.java` -- tests d'authentification existants, à ne pas perturber (l'utilisateur `dispatcher` ne doit pas être verrouillé).
- `readme.md` -- tableau des services (`edge` : `/auth/` vers `keycloak`), section authentification.

## Tasks & Acceptance

**Execution:**
- [x] `infra/edge/nginx.conf` -- routes `/auth/realms/medhead/` et `/auth/resources/`, 404 sur le reste de `/auth/`.
- [x] `infra/keycloak/medhead-realm.json` -- protection contre la force brute (5 échecs, 60 s croissant jusqu'à 15 min, temporaire).
- [x] `KeycloakSupport` -- création, par l'API d'administration, d'un utilisateur et d'un client public à mot de passe direct, propres au test ; lecture de l'état de verrouillage.
- [x] Test -- 5 mauvais mots de passe pour cet utilisateur, puis le bon : refusé, et l'API d'administration le dit verrouillé.
- [x] `readme.md` -- routes d'`edge` et protection contre la force brute.

**Acceptance Criteria:**
- Given la PoC, when on appelle `/auth/admin/…`, `/auth/realms/master/…` ou `/auth/realms/medhead-x/` via `https://localhost`, then 404 ; when on demande un jeton sous `/auth/realms/medhead/` puis une recommandation, then 200 ; and la page de connexion du realm `medhead` s'affiche avec ses ressources.
- Given la CI, when Tests Java tourne, then le test de verrouillage passe sur le realm versionné, sans perturber les autres tests d'authentification.

## Implementation Notes

- Implémenté directement dans la session (sans sous-agent de code).
- `infra/edge/nginx.conf` : `location ^~ /auth/realms/medhead/` et `^~ /auth/resources/` vers `keycloak:8080`, `^~ /auth/` → 404 ; en-tête du fichier à jour. `nginx -t` vérifié dans un conteneur nginx.
- `infra/keycloak/medhead-realm.json` : `bruteForceProtected: true`, `permanentLockout: false`, `failureFactor: 5`, `waitIncrementSeconds: 60`, `maxFailureWaitSeconds: 900`.
- `KeycloakSupport` : `ensurePasswordUser` (client public à mot de passe direct et utilisateur sans rôle, créés par l'API d'administration du conteneur de test ; prénom, nom et adresse renseignés, exigés par le profil utilisateur de Keycloak 26 pour ne pas bloquer la connexion), `bruteForceStatus`. `KeycloakBruteForceTest` : connexion acceptée, puis 5 échecs espacés de 1,1 s (contrôle de connexion rapide de Keycloak), non verrouillé après 1 à 4 échecs, verrouillé au 5e (`disabled` côté administration), bon mot de passe refusé. Vérifié qu'il échoue avec `bruteForceProtected: false` et avec `failureFactor: 30`.
- Le test n'utilise ni le contexte Spring ni l'utilisateur `dispatcher` : les autres tests d'authentification ne sont pas touchés (7 tests Keycloak verts ensemble).
- Readme : tableau des services (routes d'`edge`) et section authentification (realm seul exposé, verrouillage).
- PoC (Keycloak et `edge` recréés, realm réimporté) : `/auth/admin/master/console/`, `/auth/admin/realms/medhead`, `/auth/realms/master/…`, `/auth/realms/medhead-x/`, `/auth/` → 404 ; découverte OIDC du realm `medhead`, page de connexion de `medhead-frontend` et sa feuille de style sous `/auth/resources/` → 200 ; émetteur `https://localhost/auth/realms/medhead` ; recommandation 200, spécialités 200. Le verrouillage n'est pas rejoué sur la PoC (aucun client du realm n'accepte le mot de passe direct, et sans compte d'administration on ne lit pas l'état) : il est prouvé par le test sur le même fichier de realm.
- Proposition (non appliquée) : reformuler AD-11 « `/auth/` vers Keycloak » en « `/auth/realms/medhead/` et `/auth/resources/` vers Keycloak ».
- Vérifié : `./mvnw -B verify` vert (171 tests).

## Verification

**Commands:**
- `./mvnw -B verify` -- expected: BUILD SUCCESS, test de verrouillage vert
- PoC : `curl -sk -o /dev/null -w '%{http_code}' https://localhost/auth/admin/master/console/` (et `realms/master`, `realms/medhead-x/`) -- expected: 404 ; jeton `medhead-load-test` puis recommandation -- expected: 200 ; page `…/realms/medhead/protocol/openid-connect/auth?client_id=medhead-frontend&…` et sa feuille de style -- expected: 200

## Review Triage Log

**Passe 1 (lens quick)** — medium 1, low 2, sans changement 1.

- medium, patch — le test enchaînait les essais sans pause : le contrôle de connexion rapide de Keycloak (deux échecs à moins de 1 s, valeurs par défaut conservées) verrouillait dès le deuxième, et le test passait avec n'importe quel seuil. Essais espacés de 1,1 s, état vérifié après chaque échec (non verrouillé jusqu'au 4e, verrouillé au 5e) ; vérifié qu'il échoue avec `failureFactor: 30`. Le retour du compte après l'attente n'est pas testé (60 s d'attente en CI) : `permanentLockout: false` le garantit.
- low, patch — readme : contrôle de connexion rapide ajouté à la description du verrouillage.
- low, patch — cases du plan non cochées : cochées à la finalisation.
- sans changement — routage d'`edge` sans test automatique : limite assumée par le plan (aucun test ne démarre `edge`), vérifié sur la PoC.

Vérification après patchs : `KeycloakBruteForceTest` vert ; `./mvnw -B verify` vert avant patch (171 tests), seul ce test a changé depuis.
