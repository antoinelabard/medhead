---
title: 'Seul un appelant authentifié obtient une recommandation'
type: feature
ticket: '4'
created: '2026-12-07'
status: built
baseline_revision: '0798387e27a054cc5b6b6b2a4611f24ae734228a'
route: full
route_source: auto
risk: high
review: quick
review_source: pinned
lenses_ran: [quick]
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/initiative-medhead-plateforme/architecture-medhead-plateforme/architecture-medhead-plateforme.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** N'importe qui obtient une recommandation : l'API n'est pas protégée (R7 de l'epic).

**Approach:** Keycloak, avec le realm `medhead` versionné sans secret, est servi par `edge` sous `/auth`. `recommendation-service` devient serveur de ressources JWT : émetteur public, clés lues par l'URL interne, audience `medhead-api`, rôle `emergency-dispatcher` requis pour recommander ; la liste des spécialités reste publique.

## Boundaries & Constraints

**Always:** AD-10, AD-11, AD-12, AD-14, AD-15. Propres à cette story :
- `quay.io/keycloak/keycloak:26.8.2`, base de Keycloak à lui seul (stockage `dev-file` du conteneur), realm importé au démarrage depuis `infra/keycloak/medhead-realm.json` ;
- realm sans secret : mot de passe de l'utilisateur de démonstration `dispatcher` et secret du client `medhead-load-test` injectés depuis `.env` (`MEDHEAD_KEYCLOAK_DISPATCHER_PASSWORD`, `MEDHEAD_KEYCLOAK_LOAD_TEST_SECRET`, obligatoires) ; aucun compte d'administration en Compose ;
- clients : `medhead-frontend` (public, Authorization Code + PKCE S256, sans mot de passe direct) et `medhead-load-test` (`client_credentials`, jeton de 30 min, compte de service avec le rôle) ; l'audience `medhead-api` est ajoutée aux jetons des deux ;
- émetteur : `${MEDHEAD_PUBLIC_URL}/auth/realms/medhead` (par défaut `https://localhost`) ; clés JWKS par `http://keycloak:8080/auth/…`, en cache ;
- `POST /api/v1/recommendations` : 401 sans jeton valide, 403 sans le rôle, en Problem Details ; `GET /api/v1/specialties` et Actuator restent sans jeton ;
- ni jeton, ni coordonnées, ni spécialité dans les journaux.

**Never:** obtention du jeton par la page Angular (epic-page-recherche) ; profil `load` et campagne de charge (epic-tenue-en-charge) ; Keycloak joignable depuis l'hôte autrement que par `edge` ; secret versionné.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Sans jeton | `POST` sans `Authorization` | 401 Problem Details, en-tête `WWW-Authenticate: Bearer` | — |
| Jeton invalide | signature, expiration, émetteur ou audience incorrects | 401 | — |
| Sans rôle | jeton valide sans `emergency-dispatcher` | 403 Problem Details | — |
| Avec rôle | jeton `medhead-load-test` ou de `dispatcher` | 200, recommandation | — |
| Spécialités | `GET /api/v1/specialties` sans jeton | 200 | — |
| Via edge | jeton obtenu sous `https://localhost/auth`, émetteur public | accepté par le service, qui lit les clés en interne | — |

</frozen-after-approval>

## Code Map

- `compose.yaml` -- `edge` (réseaux `edge` et `backend`, attend les services sains), modèle de sonde `bash /dev/tcp` (`x-java-readiness`) ; Keycloak à ajouter sur `backend`.
- `infra/edge/nginx.conf` -- routes `/` et `/api/` par variable et résolveur Docker, en-têtes `X-Forwarded-*` déjà posés : ajouter `/auth/`.
- `contracts/openapi/medhead-api.yaml` -- ajouter le schéma de sécurité Bearer JWT sur le seul `POST`, réponses 401 et 403.
- `services/recommendation-service/pom.xml` -- ajouter le serveur de ressources OAuth2 et `spring-security-test`.
- `services/recommendation-service/src/main/resources/application.yml` -- propriétés `spring.security.oauth2.resourceserver.jwt` (`jwk-set-uri` interne, `issuer-uri` public, `audiences`) ; port de gestion 8081 déjà séparé.
- `services/recommendation-service/src/test/.../RecommendationsApiContractTest.java`, `bdd/RecommandationSteps.java` -- appels `POST` à authentifier (`jwt()` de Spring Security Test).
- `services/recommendation-service/src/test/.../support/IntegrationTest.java` -- modèle de conteneur partagé (OSRM, Kafka).

## Tasks & Acceptance

**Execution:**
- [ ] `infra/keycloak/medhead-realm.json` -- realm `medhead`, rôle, deux clients, portée d'audience `medhead-api`, utilisateur `dispatcher`, placeholders d'environnement pour les secrets.
- [ ] `compose.yaml`, `.env.example` -- service `keycloak` (`start-dev --import-realm`, chemin `/auth`, `KC_HOSTNAME` public, en-têtes de proxy, sonde de santé), `edge` et `recommendation-service` qui l'attendent ; variables obligatoires.
- [ ] `infra/edge/nginx.conf` -- `/auth/` vers `keycloak:8080`, sans réécriture.
- [ ] `contracts/openapi/medhead-api.yaml` -- sécurité du `POST`, réponses 401 et 403.
- [ ] `recommendation-service` -- `adapters/in/web/SecurityConfiguration` (règles, rôles de `realm_access.roles`, réponses 401 et 403 en Problem Details) ; `application.yml` (`MEDHEAD_RECOMMENDATION_SERVICE_JWT_ISSUER`, `_JWK_SET_URI`).
- [ ] Tests -- règles d'accès avec `jwt()` (401, 403, 200, spécialités et Actuator publics) ; Keycloak en Testcontainers avec le realm versionné : jetons réels, 200 avec rôle, 403 sans rôle, 401 sans jeton et avec mauvais émetteur ; tests existants authentifiés ; aucun jeton dans les journaux.
- [ ] `readme.md` -- authentification, variables, exemple `curl` avec jeton via `edge`.

**Acceptance Criteria:**
- Given la CI, when « Tests Java » tourne, then le test Keycloak (401, 403, 200) et les scénarios Cucumber authentifiés passent.
- Given la PoC démarrée avec un `.env` complet, when on obtient un jeton `medhead-load-test` sur `https://localhost/auth/realms/medhead/protocol/openid-connect/token` puis qu'on poste avec lui, then 200 ; sans jeton, 401.

## Implementation Notes

- Implémenté directement dans la session (sans sous-agent de code).
- Realm : mappeur d'audience `medhead-api` posé sur chaque client ; une portée de client déclarée au niveau du realm empêchait Keycloak de créer ses portées par défaut (`roles`, `basic`), et le jeton perdait `realm_access` (constaté sur un Keycloak d'essai).
- `SecurityConfiguration` : chaîne sans session ni CSRF, `POST /api/v1/recommendations` exige `ROLE_emergency-dispatcher` (converti de `realm_access.roles`), tout le reste public ; 401 et 403 en Problem Details avec `WWW-Authenticate`. `issuer-uri` + `jwk-set-uri` + `audiences` de Spring Boot, sans code de décodage.
- Tests : `Dispatcher` (jetons simulés avec autorité `ROLE_*` posée, la conversion de l'application n'étant pas appelée par `jwt()`) ; `KeycloakAuthenticationTest` (Keycloak 26.8.2 réel, realm versionné, émetteur public fictif `https://public.medhead.test`, client sans rôle créé par un administrateur du seul conteneur de test).
- Compose : `keycloak` en `start-dev --import-realm`, santé sur le port de gestion 9000 non routé ; `edge` route `/auth/` (tampons d'en-têtes agrandis pour les réponses de Keycloak) ; secrets obligatoires (`:?`).
- Vérifié : `./mvnw -B verify` vert (126 tests) ; tests Angular verts (client régénéré avec le schéma de sécurité) ; Compose complet sain ; via edge : `iss` = `https://localhost/auth/realms/medhead`, 401 avec `WWW-Authenticate: Bearer` sans jeton, 200 avec jeton `medhead-load-test`, spécialités publiques, `/auth/health/ready` non exposé (404) ; aucun jeton dans les journaux.
- Le `.env` de l'utilisateur ne contient pas encore les deux secrets Keycloak : vérification faite avec des valeurs temporaires passées en variables d'environnement.

## Plan Change Log

## Review Triage Log

**Passe 1 (lens quick)** — high 0, medium 3, low 3, defer 1, sans changement 1. Aucun intent_gap ni bad_plan.

| # | Constat | Verdict | Route | Preuve / action |
|---|---------|---------|-------|-----------------|
| 1 | Le cas « avec rôle → 200 » acceptait aussi 422 selon les données présentes sur le Kafka partagé | medium | patch | Vérifié. Les deux tests chargent leur propre hôpital (spécialité réservée) et exigent 200. |
| 2 | Mauvais émetteur et mauvaise audience non testés : le jeton « étranger » échouait sur la signature | medium | patch | Vérifié. Client `no-audience` (signé par `medhead`, rôle présent, sans audience) → 401 ; `WrongIssuerTest` : contexte attendant un autre émetteur, jeton valide → 401. `KeycloakSupport` partagé, clients créés par l'API d'administration du seul conteneur de test. |
| 3 | « Aucun jeton dans les journaux » vérifié seulement à la main | low | patch | Assertions sur la sortie capturée (jeton complet et préfixe `eyJ`). |
| 4 | Un jeton invalide sur `GET /api/v1/specialties` donnait 401 | medium | patch | Vérifié (`BearerTokenAuthenticationFilter`). `BearerTokenResolver` qui ignore le jeton hors routes protégées ; testé en `jwt()` et avec Keycloak ; vérifié via edge (200). |
| 5 | Routes `/api/**` non listées ouvertes par défaut | low | patch | `/api/**` exige le rôle, seules les spécialités sont publiques ; test sur une route inexistante (401 puis 403). |
| 6 | Starter `spring-boot-starter-oauth2-resource-server` déprécié | low | patch | Remplacé par `spring-boot-starter-security-oauth2-resource-server` (présent dans la nomenclature 4.1.3). |
| 7 | `medhead-load-test` importé dans le profil `app`, alors qu'AD-10 le réserve au profil `load` | low | defer | Inscrit dans le plan approuvé, mais l'écart avec AD-10 n'était pas tracé ; à trancher avec epic-tenue-en-charge (deferred-work.md). |
| 8 | Deux secrets désormais obligatoires dans `.env` | — | sans changement | Comportement voulu (plan, AD-14) ; l'utilisateur est prévenu. |

Vérification après patchs : `./mvnw -B verify` vert (131 tests) ; via edge : 200 avec jeton, spécialités 200 avec un jeton invalide.

## Design Notes

- Keycloak remplace les variables `${VAR}` du fichier importé par l'environnement : le realm reste versionné sans secret.
- En test, un compte d'administration temporaire sur le seul conteneur de test crée un client sans rôle, pour obtenir un jeton valide qui doit recevoir 403.
- `issuer-uri` et `jwk-set-uri` ensemble : Spring vérifie l'émetteur sans découverte réseau et lit les clés en interne ; l'URL publique n'a jamais besoin d'être joignable depuis le service.

## Verification

**Commands:**
- `./mvnw -B verify` -- expected: BUILD SUCCESS.
- `docker compose --profile app up -d --build --wait` -- expected: `keycloak` sain.
- `TOKEN=$(curl -sk -d grant_type=client_credentials -d client_id=medhead-load-test -d client_secret=… https://localhost/auth/realms/medhead/protocol/openid-connect/token | jq -r .access_token)` puis `POST` avec `Authorization: Bearer $TOKEN` -- expected: 200 ; sans en-tête : 401.
