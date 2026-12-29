---
title: "Le client de charge n'existe qu'avec le profil load"
type: feature
ticket: '5'
created: '2026-12-23'
status: built
baseline_revision: '46051350530f74aecb09b600518327bc9117ec6d'
route: full
route_source: auto
risk: high
review: thorough
review_source: pinned
lenses_ran: [blind-hunter, edge-case-hunter, verification-gap, intent-alignment]
review_loop_iteration: 0
followup_review_recommended: true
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
- [x] `infra/keycloak/medhead-realm.json`, `infra/keycloak/medhead-load-test.json` -- client et compte de service déplacés dans la définition propre au profil `load`, sans secret.
- [x] `compose.yaml` -- `keycloak` : secret de charge retiré, `KC_BOOTSTRAP_ADMIN_USERNAME` fixe et `KC_BOOTSTRAP_ADMIN_PASSWORD: ${MEDHEAD_KEYCLOAK_ADMIN_PASSWORD:-}` (sans valeur, aucun admin créé : vérifié au build) ; `keycloak-load-test-client` (profil `load`, `backend`, après `keycloak` sain, secret en `:-`) ; `jmeter` attend sa fin (`service_completed_successfully`).
- [x] `tests/load/run.sh` -- même commande ; contrôle des deux secrets avant de démarrer.
- [x] `KeycloakSupport.java` + les deux tests -- `ensureLoadTestClient()` ; nouveau test de refus avec le realm seul.
- [x] `.github/workflows/ci.yml` -- générer et masquer `MEDHEAD_KEYCLOAK_ADMIN_PASSWORD` ; ne plus générer ni exiger le secret de charge ; après démarrage, demande `client_credentials` refusée.
- [x] `readme.md`, `.env.example` -- secrets obligatoires : PostgreSQL, `dispatcher`, admin Keycloak ; secret de charge requis seulement avec `load` ; démonstration : `docker compose --profile load run --rm keycloak-load-test-client` sur la pile de démo, puis le même `curl`.

**Acceptance Criteria:**
- Given la CI, when le job E2E démarre la pile `app` sans le secret de charge, then la demande `client_credentials` est refusée et les E2E restent verts.
- Given `.env` rempli, when on lance `tests/load/run.sh`, then le tir obtient son jeton et produit son rapport.
- Given `./mvnw verify` dans `recommendation-service`, then les tests Keycloak sont verts, refus hors `load` compris.
- Given un `.env` sans `MEDHEAD_KEYCLOAK_ADMIN_PASSWORD`, when la pile `app` démarre, then elle démarre, aucun compte administrateur n'existe, et `keycloak-load-test-client` refuse de démarrer en nommant la variable.

## Implementation Notes

- Fichiers : `infra/keycloak/medhead-realm.json` (client et compte de service retirés, rien d'autre), `infra/keycloak/medhead-load-test.json` (nouveau : représentation `partialImport` avec `ifResourceExists: OVERWRITE`, client + compte de service, sans secret), `infra/keycloak/load-test-client.sh` (nouveau : script du service ponctuel, monté en lecture seule comme `generate-dev-cert.sh`), `compose.yaml`, `tests/load/run.sh`, `KeycloakSupport.java`, `KeycloakAuthenticationTest.java`, `WrongIssuerTest.java`, `LoadTestClientOnlyWithLoadProfileTest.java` (nouveau), `.github/workflows/ci.yml`, `readme.md`, `.env.example`.
- Surprise 1 (vérifiée au build, comme le demandait la tâche) : avec `KC_BOOTSTRAP_ADMIN_USERNAME` fixé et `KC_BOOTSTRAP_ADMIN_PASSWORD` vide, Keycloak 26.8.2 refuse de démarrer (« bootstrap-admin-username available only when bootstrap admin password is set ») : la pile `app` sans le secret admin ne démarrait plus. `KC_BOOTSTRAP_ADMIN_USERNAME` est donc retiré ; Keycloak prend son nom par défaut `temp-admin` quand le mot de passe est défini, et aucun admin sinon (journal sans création d'admin, connexion `temp-admin` refusée). Le script utilise `temp-admin` (surchargeable par `MEDHEAD_KEYCLOAK_ADMIN_USERNAME`). Voir Plan Change Log.
- Surprise 2 : `kcadm.sh create partialImport -s 'clients[0].secret=…'` échoue (`ArrayNode cannot be cast to ObjectNode`) : `-s` ne descend pas dans un tableau. Le script fait donc `partialImport` sans secret, puis `kcadm update clients/<id> -s secret=…` (toujours par `-s`, conforme à la décision). Vérifié : secrets `0123`, `12345`, `true`, `{x}`, avec guillemet et espace, tous acceptés tels quels. Le mot de passe admin passe par `KC_CLI_PASSWORD` (jamais sur la ligne de commande) ; le secret du client, lui, est sur la ligne de commande de `kcadm` dans le conteneur ponctuel le temps de l'appel (inhérent à `-s`).
- Relance (matrice) : `partialImport` OVERWRITE remplace client et compte de service (`overwritten: 2`), un seul client et un seul compte ensuite, rôle `emergency-dispatcher` conservé, l'ancien secret refusé, celui du `.env` accepté.
- Tests : `KeycloakSupport` n'injecte plus le secret de charge ; au démarrage du conteneur (seul le realm importé, avant tout `ensureLoadTestClient()`), il enregistre la réponse d'une demande `client_credentials` pour `medhead-load-test` ; `LoadTestClientOnlyWithLoadProfileTest` vérifie qu'elle est un 4xx sans `access_token`, que le realm versionné n'a ni le client ni le compte, et qu'après application de la définition (deux fois) le jeton dure 1800 s, a l'audience, le rôle et l'émetteur public, sans doublon. `ensureLoadTestClient()` lit `medhead-load-test.json`, vérifie qu'il n'a pas de secret, ajoute le secret de test dans l'arbre JSON et appelle `POST /admin/realms/medhead/partialImport` (un appel, au lieu de l'import puis `update` du script : même définition, même résultat).
- CI : `MEDHEAD_KEYCLOAK_ADMIN_PASSWORD` généré et masqué comme les deux autres ; le secret de charge n'est plus généré, et l'étape échoue s'il est défini dans le `.env` de l'exécution ; nouvelle étape « Client de charge absent hors profil load » après les ports publiés : `client_credentials` par edge avec un secret d'essai aléatoire masqué, échoue si le statut n'est pas 4xx ou si la réponse a un `access_token` (corps jamais affiché, fichier supprimé).
- `.env.example` / readme : la tâche dit « secrets obligatoires : PostgreSQL, dispatcher, admin Keycloak », la décision figée dit l'admin facultatif hors charge. Retenu : le readme demande de choisir ces trois secrets, en précisant que Compose n'exige que les deux premiers et que sans l'admin la pile démarre sans compte d'administration mais le profil `load` refuse ; `.env.example` marque l'admin et le secret de charge « OBLIGATOIRE pour le profil load ».
- Comportement constaté : `docker compose --profile load run --rm keycloak-load-test-client` sur une pile existante recrée `keycloak` si sa configuration a changé (par exemple `MEDHEAD_KEYCLOAK_ADMIN_PASSWORD` ajouté au `.env`) : Keycloak repart neuf (dev-file sans volume), le client est ajouté ensuite ; `recommendation-service` accepte les jetons signés par les nouvelles clés sans redémarrage (vérifié : 200 sur la recommandation). Pour la démo de l'utilisateur, dont le `.env` n'a pas encore `MEDHEAD_KEYCLOAK_ADMIN_PASSWORD`, ce sera le cas au premier lancement ; l'utilisateur `dispatcher` est réimporté avec le même mot de passe.

- Vérifications (2026-12-29) : `./mvnw -B verify -pl services/recommendation-service -am` vert (134 tests du service, dont `LoadTestClientOnlyWithLoadProfileTest` 3/3, `KeycloakAuthenticationTest` 6/6, `WrongIssuerTest`, `KeycloakBruteForceTest`). `docker compose --profile app config -q` réussi avec un `.env` sans secret de charge ni admin, et avec le `.env` de l'utilisateur. Projet à part `medheadcheck` (profil `app`, edge sur 18443, images `local` existantes sans reconstruction, `frontend:load` n'existant pas et aucune nouvelle étiquette n'étant permise), sans `MEDHEAD_KEYCLOAK_ADMIN_PASSWORD` ni secret de charge : pile saine ; `client_credentials` pour `medhead-load-test` par `https://localhost:18443/auth/...` → HTTP 401 `invalid_client`, aucun `access_token` ; `/auth/admin/` et `/auth/realms/master/` → 404 ; aucun admin créé ; `keycloak-load-test-client` sort en 1 en nommant `MEDHEAD_KEYCLOAK_ADMIN_PASSWORD`, puis (admin défini, secret vide) `MEDHEAD_KEYCLOAK_LOAD_TEST_SECRET`. Avec les deux (valeurs jetables) : client ajouté, relancé sans doublon, jeton de 1800 s, `iss` public, audience `medhead-api`, rôle `emergency-dispatcher`, recommandation 200 par edge. Projet supprimé (`down -v`). `tests/load/run.sh` sans admin → s'arrête en nommant `MEDHEAD_KEYCLOAK_ADMIN_PASSWORD`, rien démarré. `tests/load/run.sh --ramp-up 20 --hold 60 --rate 50` (secrets jetables dans l'environnement, pile de démo en marche à côté) : client ajouté, jeton obtenu, 2 950 requêtes, 50,1 req/s, p95 17 ms, p99 30,5 ms, 0 % d'erreurs, 0 degraded, 3 not-requested (0,10 %), critère tenu ; rapport `tests/load/results/20261229T215146Z/report/index.html` ; projet supprimé. `gh pr checks` non lancé : ni commit ni PR dans ce build.

- Corrections après revue (2026-12-29) : admin nommé `temp-admin` dans readme et `.env.example` ; readme : seuls PostgreSQL et `dispatcher` à choisir, admin et secret de charge réservés au profil `load` et à la démo en ligne de commande, admin à laisser vide sinon. CI : le `.env` de la pile `app` laisse l'admin et le secret de charge vides (vérifié) ; nouvelle étape finale « Client de charge avec le profil load » (secrets en variables de l'étape, masqués) : `keycloak` recréé avec l'admin, `kcadm` (mot de passe lu dans l'environnement du conteneur) → 0 client, `keycloak-load-test-client` deux fois, jeton par edge 200 avec `access_token` (non affiché), 1 client, refus avec secret de charge vide ; étape jouée telle quelle sur le projet `medheadcheck` (sortie 0), puis `down -v`. Tests : nombre de clients `medhead-load-test` relevé par l'API d'administration au même instant que le refus (0 attendu) ; jeton revérifié (rôle, audience, durée, émetteur) après la seconde application. `compose.yaml` : image Keycloak en ancre `x-keycloak-image`, commentaire liant `temp-admin` à la version ; commentaires `jmeter`/`run.sh` : l'ordre vient du `compose run keycloak-load-test-client` explicite, jmeter étant lancé avec `--no-deps`.

## Plan Change Log

- 2026-12-29 — Tâche `compose.yaml` : « `KC_BOOTSTRAP_ADMIN_USERNAME` fixe » remplacé par l'absence de cette variable (nom par défaut `temp-admin`), parce que Keycloak 26.8.2 refuse de démarrer avec un nom d'admin et un mot de passe vide, ce qui contredisait la décision figée (admin facultatif hors charge, « sans valeur, aucun admin créé »). Le nom reste fixe en pratique (défaut de l'image épinglée).

## Review Triage Log

### 2026-12-29 — Review pass (thorough)
- verdicts: 29 findings — high 0, medium 9, low 15, false 5, maybe-false 0
- findings:
  - `[low]` `[patch]` (blind-hunter) Nom de l'admin `admin` dans le readme et `.env.example`, compte réel `temp-admin` — corrigé dans les deux.
  - `[medium]` `[patch]` (blind-hunter) Sonde CI « client absent » : 401 `invalid_client` que le client soit absent ou présent — kcadm `get clients` = `[]` en CI ; compte à 0 au démarrage dans `KeycloakSupport`.
  - `[medium]` `[patch]` (blind-hunter) Chemin réel (`load-test-client.sh`, `temp-admin`, `kcadm update`) jamais exécuté — étape CI « Client de charge avec le profil load » : deux lancements, jeton 200 par edge, un seul client, refus d'un secret vide.
  - `[medium]` `[patch]` (blind-hunter) La CI génère un mot de passe admin : défaut « aucun admin » non exercé — `.env` de la CI laisse l'admin et le secret de charge vides et le vérifie ; admin seulement dans l'étape finale, en variables de shell.
  - `[low]` `[patch]` (blind-hunter) Readme : « trois secrets » contredit l'admin facultatif — deux secrets à choisir ; admin et secret de charge réservés au profil `load`, laisser l'admin vide sinon.
  - `[low]` `[patch]` (blind-hunter) `depends_on` de `jmeter` contourné par `--no-deps` — commentaire dans `compose.yaml` et `run.sh` : l'ordre vient du `compose run` explicite.
  - `[low]` `[reject]` (blind-hunter) Secret sur la ligne de commande de `kcadm update -s` — visible seulement dans l'espace de processus du conteneur ponctuel, le temps de l'appel ; `-s` est la décision figée ; un corps JSON construit en shell (pas de `jq` dans l'image) ajouterait un risque d'échappement.
  - `[false]` `[reject]` (blind-hunter) Plan en revue sans journal de triage — triage en cours (ce journal) ; ligne de tâche « USERNAME fixe » : correction du plan, écart consigné dans le Plan Change Log.
  - `[low]` `[patch]` (blind-hunter) Image Keycloak dupliquée — ancre `x-keycloak-image` partagée, commentaire liant `temp-admin` à la version.
  - `[low]` `[reject]` (blind-hunter) Sonde au démarrage dans l'initialiseur statique : une erreur fait échouer toutes les classes Keycloak — un incident réseau juste après la stratégie d'attente du conteneur est improbable, et l'échec reste bruyant ; une sonde paresseuse ajoute de la synchronisation.
  - `[low]` `[patch]` (blind-hunter) Test 30 min : aucune authentification après la réimportation (OVERWRITE) — nouveau jeton après le second passage, rôle, audience, durée et émetteur revérifiés.
  - `[medium]` `[patch]` (verification-gap) Script du profil `load` jamais exécuté par un test ou la CI — même correctif que la 3e ligne.
  - `[medium]` `[patch]` (verification-gap) Contrôle « client absent » aveugle (CI et test Java) — même correctif que la 2e ligne.
  - `[medium]` `[patch]` (verification-gap) Démarrage sans mot de passe admin plus couvert en CI — même correctif que la 4e ligne.
  - `[low]` `[patch]` (verification-gap, autre) Nom de l'admin faux dans la doc — même correctif que la 1re ligne.
  - `[low]` `[patch]` (edge-case-hunter) `readme.md:401` admin `admin` — même correctif que la 1re ligne.
  - `[low]` `[patch]` (edge-case-hunter) `.env.example` admin `admin` — même correctif que la 1re ligne.
  - `[medium]` `[patch]` (edge-case-hunter) Sonde CI aléatoire aveugle — même correctif que la 2e ligne.
  - `[medium]` `[patch]` (edge-case-hunter) Refus Java avec `LOAD_TEST_SECRET` non injecté, aveugle — même correctif que la 2e ligne.
  - `[low]` `[reject]` (edge-case-hunter) Import réussi puis `kcadm update` en échec : client au secret généré — le script s'arrête en erreur (`set -e`), `run.sh` et la CI échouent bruyamment ; relancer le service (OVERWRITE) répare ; un nettoyage compensatoire ajoute une branche.
  - `[low]` `[reject]` (edge-case-hunter) Garde-fou de `run.sh` : un mot de passe admin court ou banal provoque un faux positif — le readme fait générer les secrets (`openssl rand`) ; un faux positif supprime le dossier bruyamment, sans fuite.
  - `[false]` `[reject]` (edge-case-hunter, claim) Tâche « `KC_BOOTSTRAP_ADMIN_USERNAME` fixe » cochée — écart imposé par Keycloak 26.8.2, consigné dans le Plan Change Log ; correction du plan hors triage.
  - `[low]` `[patch]` (edge-case-hunter, claim) `jmeter` « attend sa fin » contourné par `--no-deps` — même correctif que la 6e ligne.
  - `[medium]` `[patch]` (intent-alignment a) Lignes de la matrice « avec load », « secret absent avec load », « relance » sans preuve automatisée — étape CI finale (3e ligne) ; le tir reste manuel (story 1).
  - `[low]` `[patch]` (intent-alignment b) Nom de l'admin mal documenté — même correctif que la 1re ligne.
  - `[false]` `[reject]` (intent-alignment c) Admin d'amorçage sans nom fixe — imposé par Keycloak 26.8.2 (nom + mot de passe vide : démarrage refusé), seul moyen de tenir « facultatif hors charge » ; consigné.
  - `[low]` `[reject]` (intent-alignment d) Secret posé en deux temps, visible sur la ligne de commande — voir la 7e et la 20e ligne.
  - `[low]` `[patch]` (intent-alignment e) Readme « trois secrets » contre « la démo garde ses deux secrets » — même correctif que la 5e ligne.
  - `[false]` `[reject]` (intent-alignment f) La démo en ligne de commande recrée `keycloak` — effet documenté dans le readme (sans volume, configuration changée) ; `recommendation-service` accepte les nouvelles clés sans redémarrage (vérifié).

## Design Notes

Vérifié avec Docker Compose v5.8.0 : `${VAR:?}` fait échouer `config` même pour un service d'un profil inactif, d'où le `:-` et le contrôle dans le service ponctuel. Le stockage dev-file de Keycloak n'a pas de volume : un client ajouté reste jusqu'à la recréation du conteneur ; dans `medhead-load`, Keycloak est neuf à chaque tir. La ligne « Sans `load` » vaut pour un `keycloak` créé sans ce profil.

## Verification

**Commands:**
- `cd services/recommendation-service && ./mvnw verify` -- expected: vert.
- `docker compose --profile app config -q` avec `.env` sans secret de charge -- expected: succès.
- `docker compose --profile app up -d --wait`, puis `curl` `client_credentials` sur `https://localhost/auth/realms/medhead/protocol/openid-connect/token` -- expected: 4xx, pas d'`access_token` (secret jamais affiché).
- `tests/load/run.sh` -- expected: rapport produit.
- `gh pr checks` -- expected: tous verts.

## Auto Run Result

- **Résumé :** `medhead-load-test` et son compte de service quittent le realm importé ; le service ponctuel `keycloak-load-test-client` (profil `load`) les ajoute depuis `infra/keycloak/medhead-load-test.json` par `kcadm` (`partialImport` OVERWRITE, puis secret par `-s`), avec l'admin d'amorçage `temp-admin` (`MEDHEAD_KEYCLOAK_ADMIN_PASSWORD`, facultatif hors charge). Le secret de charge n'est plus exigé qu'avec `load` ; la pile `app` démarre sans admin ni secret de charge.
- **Fichiers :** `infra/keycloak/medhead-realm.json`, `medhead-load-test.json`, `load-test-client.sh` ; `compose.yaml` ; `tests/load/run.sh` ; `KeycloakSupport.java`, `KeycloakAuthenticationTest`, `WrongIssuerTest`, `LoadTestClientOnlyWithLoadProfileTest` ; `.github/workflows/ci.yml` ; `readme.md` ; `.env.example`.
- **Revue (thorough, 4 lentilles) :** 29 constats — 19 corrigés (9 medium, 10 low ; regroupés en 8 corrections), 10 rejetés avec leur raison (5 faux, 5 low).
- **Relecture de suivi recommandée :** oui (9 medium corrigés) — risque non vérifié nommé : l'étape CI « Client de charge avec le profil load » n'a tourné qu'en local (projet séparé), pas encore sur GitHub.
- **Vérification :** `./mvnw -B verify -pl services/recommendation-service` vert (134 tests) ; `docker compose --profile app config -q` sans secret de charge ni admin ; projet séparé : pile `app` saine sans admin, 401 `invalid_client`, aucun admin, refus du service ponctuel en nommant la variable, client ajouté sans doublon, jeton de 1 800 s ; script de l'étape CI exécuté localement (exit 0) ; tir `run.sh --rate 50` : jeton obtenu, p99 30,5 ms, critère tenu.
- **Risques résiduels :** le `.env` de l'utilisateur doit recevoir `MEDHEAD_KEYCLOAK_ADMIN_PASSWORD` pour `run.sh` ; lancer la démo en ligne de commande recrée `keycloak` (reconnexion de la page) ; disque à 98 %.
