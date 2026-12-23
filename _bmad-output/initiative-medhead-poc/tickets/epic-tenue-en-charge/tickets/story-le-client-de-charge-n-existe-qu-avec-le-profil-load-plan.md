---
title: "Le client de charge n'existe qu'avec le profil load"
type: feature
ticket: '5'
created: '2026-12-23'
status: ready-for-dev
baseline_revision: ''
route: full
route_source: auto
risk: high
review: ''
review_source: ''
lenses_ran: []
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/initiative-medhead-poc/tickets/epic-tenue-en-charge/epic-tenue-en-charge.md'
  - '{project-root}/_bmad-output/initiative-medhead-plateforme/architecture-medhead-plateforme/architecture-medhead-plateforme.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Le realm versionné crée `medhead-load-test` dans toute pile démarrée, et Compose exige son secret partout. AD-10 le réserve au profil `load` (epic R5, report de la story 2.4 dans `deferred-work.md`).

**Approach:** Retirer le client et son compte de service du realm importé ; les ajouter seulement avec le profil `load`, depuis une définition versionnée sans secret. Le secret n'est plus exigé qu'avec ce profil. Tests, CI, readme et `.env.example` suivent.

**Décisions (2026-12-23) :**
- Un service ponctuel `keycloak-load-test-client` du profil `load` (image Keycloak 26.8.2) lance `kcadm.sh` `partialImport` de `infra/keycloak/medhead-load-test.json` (`ifResourceExists=OVERWRITE`), secret passé par `-s` car l'API d'administration ne remplace pas les `${}`.
- Il s'authentifie avec un admin d'amorçage (`KC_BOOTSTRAP_ADMIN_*`), dont le mot de passe est un nouveau secret `MEDHEAD_KEYCLOAK_ADMIN_PASSWORD` dans `.env` : généré en CI avec `::add-mask::`, jamais versionné, jamais exposé par `edge`. Il est facultatif hors charge (décision du 2026-12-23) : `:-` sur `keycloak`, et sans lui aucun compte administrateur n'est créé ; seul `keycloak-load-test-client` l'exige et refuse de démarrer s'il est vide, en nommant la variable. La démo garde ses deux secrets.
- `MEDHEAD_KEYCLOAK_LOAD_TEST_SECRET` passe en `:-` dans `compose.yaml` (`:?` échoue même pour un profil inactif) ; le service ponctuel refuse une valeur vide en nommant la variable.
- Démonstration du readme : profil `load`, même `curl`.
- Tests : `KeycloakSupport.ensureLoadTestClient()` applique la même définition versionnée par l'admin de test ; un test prouve le refus quand seul le realm est importé.

## Boundaries & Constraints

**Always:**
- AD-10 inchangé pour le client de charge : `client_credentials`, jeton de 30 min, audience `medhead-api`, rôle `emergency-dispatcher`, `iss` public.
- AD-14 : aucun secret versionné ni affiché.
- `medhead-frontend`, `dispatcher` et les réglages du realm inchangés.
- Le tir passe toujours par `tests/load/run.sh` (story 1), dans le projet `medhead-load`.

**Never:**
- amender AD-10 pour garder le client partout ; un second realm (l'émetteur reste `medhead`) ;
- console d'administration ou realm `master` exposés par `edge` (`location ^~ /auth/ { return 404; }` reste) ;
- mot de passe direct activé sur un client existant.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Sans `load` | pile `app` neuve ; `client_credentials` pour `medhead-load-test` | refusée (4xx, aucun jeton) | — |
| Avec `load` | `tests/load/run.sh` | jeton de 30 min, tir et rapport | — |
| Secret absent, sans `load` | `.env` sans `MEDHEAD_KEYCLOAK_LOAD_TEST_SECRET` | la pile `app` démarre | — |
| Secret absent, avec `load` | idem, profil `load` | échec explicite qui nomme la variable | aucun client créé avec un secret vide |
| Relance du service ponctuel | client déjà présent | aucun doublon, secret celui du `.env` | — |

</frozen-after-approval>

## Code Map

- `infra/keycloak/medhead-realm.json` -- client `medhead-load-test` (l.61-90) et `service-account-medhead-load-test` (l.113-120) : à sortir.
- `compose.yaml` -- `keycloak` (`start-dev --import-realm`, dev-file sans volume, sans admin, secret de charge en `:?` l.162) ; `jmeter` et projet `medhead-load` de la story 1.
- `services/recommendation-service/src/test/java/com/medhead/recommendation/support/KeycloakSupport.java` -- importe le realm, `LOAD_TEST_SECRET`, admin de test, `ensureServiceClient`.
- `.../adapters/in/web/KeycloakAuthenticationTest.java` (l.83-84), `.../WrongIssuerTest.java` (l.37) -- jetons `medhead-load-test`.
- `.github/workflows/ci.yml` -- l.176-202 : génère et exige `MEDHEAD_KEYCLOAK_LOAD_TEST_SECRET`.
- `readme.md` -- l.28 (secrets), l.262-276 (clients, démonstration `client_credentials`), section « Tenue en charge ».
- `.env.example` -- l.38-42.

## Tasks & Acceptance

**Execution:**
- [ ] `infra/keycloak/medhead-realm.json`, `infra/keycloak/medhead-load-test.json` -- client et compte de service déplacés dans la définition propre au profil `load`, sans secret.
- [ ] `compose.yaml` -- `keycloak` : secret de charge retiré, `KC_BOOTSTRAP_ADMIN_USERNAME` fixe et `KC_BOOTSTRAP_ADMIN_PASSWORD: ${MEDHEAD_KEYCLOAK_ADMIN_PASSWORD:-}` (sans valeur, aucun admin créé : vérifié au build) ; `keycloak-load-test-client` (profil `load`, `backend`, après `keycloak` sain, secret en `:-`) ; `jmeter` attend sa fin (`service_completed_successfully`).
- [ ] `tests/load/run.sh` -- même commande ; contrôle des deux secrets avant de démarrer.
- [ ] `KeycloakSupport.java` + les deux tests -- `ensureLoadTestClient()` ; nouveau test de refus avec le realm seul.
- [ ] `.github/workflows/ci.yml` -- générer et masquer `MEDHEAD_KEYCLOAK_ADMIN_PASSWORD` ; ne plus générer ni exiger le secret de charge ; après démarrage, demande `client_credentials` refusée.
- [ ] `readme.md`, `.env.example` -- secrets obligatoires : PostgreSQL, `dispatcher`, admin Keycloak ; secret de charge requis seulement avec `load` ; démonstration : `docker compose --profile load run --rm keycloak-load-test-client` sur la pile de démo, puis le même `curl`.

**Acceptance Criteria:**
- Given la CI, when le job E2E démarre la pile `app` sans le secret de charge, then la demande `client_credentials` est refusée et les E2E restent verts.
- Given `.env` rempli, when on lance `tests/load/run.sh`, then le tir obtient son jeton et produit son rapport.
- Given `./mvnw verify` dans `recommendation-service`, then les tests Keycloak sont verts, refus hors `load` compris.
- Given un `.env` sans `MEDHEAD_KEYCLOAK_ADMIN_PASSWORD`, when la pile `app` démarre, then elle démarre, aucun compte administrateur n'existe, et `keycloak-load-test-client` refuse de démarrer en nommant la variable.

## Implementation Notes

## Plan Change Log

## Review Triage Log

## Design Notes

Vérifié avec Docker Compose v5.8.0 : `${VAR:?}` fait échouer `config` même pour un service d'un profil inactif, d'où le `:-` et le contrôle dans le service ponctuel. Le stockage dev-file de Keycloak n'a pas de volume : un client ajouté reste jusqu'à la recréation du conteneur ; dans `medhead-load`, Keycloak est neuf à chaque tir. La ligne « Sans `load` » vaut pour un `keycloak` créé sans ce profil.

## Verification

**Commands:**
- `cd services/recommendation-service && ./mvnw verify` -- expected: vert.
- `docker compose --profile app config -q` avec `.env` sans secret de charge -- expected: succès.
- `docker compose --profile app up -d --wait`, puis `curl` `client_credentials` sur `https://localhost/auth/realms/medhead/protocol/openid-connect/token` -- expected: 4xx, pas d'`access_token` (secret jamais affiché).
- `tests/load/run.sh` -- expected: rapport produit.
- `gh pr checks` -- expected: tous verts.
