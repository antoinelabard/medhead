---
title: "Grafana montre la charge en direct"
type: feature
ticket: '2'
created: '2026-12-23'
status: built
baseline_revision: 'd5294f12e41965b81c7af1e134f56c4250d40554'
route: full
route_source: auto
risk: medium
review: quick
review_source: pinned
lenses_ran: [quick]
review_loop_iteration: 0
followup_review_recommended: false
context:
  - '{project-root}/_bmad-output/initiative-medhead-poc/tickets/epic-tenue-en-charge/epic-tenue-en-charge.md'
  - '{project-root}/_bmad-output/initiative-medhead-plateforme/architecture-medhead-plateforme/architecture-medhead-plateforme.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Le tir de la story 1 ne produit qu'un rapport JMeter après coup : personne ne voit latence, débit ni erreurs pendant le tir, et `recommendation-service` n'expose que `health` et `metrics`, sans histogramme (epic R2).

**Approach:** `recommendation-service` expose `/actuator/prometheus` sur 8081 avec la latence HTTP en histogramme et un seuil à 200 ms (AD-15). Un profil `observability` lance Prometheus et Grafana dans leurs propres conteneurs, démarré par `tests/load/run.sh` avec `load` dans le projet `medhead-load`. Source et tableau de bord sont versionnés dans `infra/` et provisionnés au démarrage (p95, p99, débit, erreurs, seuils 200 ms et 800 req/s) ; le readme est complété.

**Décisions (2026-12-23) :**
- Grafana publié sur `127.0.0.1` seulement (`MEDHEAD_GRAFANA_PORT`, 3000 par défaut), lecteur anonyme en lecture seule, formulaire de connexion désactivé. Prometheus n'est pas publié sur l'hôte.
- `percentiles-histogram` et `slo` à 200 ms, limités à `http.server.requests`.
- Panneaux sur `uri="/api/v1/recommendations"`, fenêtre 30 s : p95/p99 par `histogram_quantile(0.95|0.99, sum by (le) (rate(http_server_requests_seconds_bucket[30s])))` ; débit `sum(rate(http_server_requests_seconds_count[30s]))` ; erreurs = part des 5xx (`outcome="SERVER_ERROR"`), 4xx affichés à part. `degraded` et `not-requested` restent dans le rapport JMeter.
- Images `prom/prometheus:v3.13.7` et `grafana/grafana:13.4.1`, confirmées par `docker pull` au build.
- Prometheus et Grafana tournent dans le projet `medhead-load` pendant le tir ; Prometheus collecte `recommendation-service-load` seul.

## Boundaries & Constraints

**Always:**
- AD-11 : 8081 jamais routé par `edge` ; `/actuator/prometheus` répond 404 par `edge`.
- Seul `recommendation-service` expose `/actuator/prometheus` (Decision 2026-12-21) ; `hospital-registry` reste sur `health` et `metrics`, écart à AD-15 assumé.
- Métriques métier préfixées `medhead_` avec l'étiquette `service` ; `instance` vient de Prometheus.
- Le profil `app` seul ne change pas : aucun port publié en plus, job CI « Tests E2E » vert sans modification.
- Plan JMeter et `tests/load/run.sh` de la story 1 réutilisés ; seul `--profile observability` s'ajoute au lancement.

**Never:**
- supervision dans le conteneur mesuré, ou limites de la story 1 modifiées ;
- métriques des autres services, alertes, journaux (fondation production-ready) ;
- préchauffage, purge de l'outbox, client `medhead-load-test` (stories 3 à 5) ; optimisation (story 6) ;
- secret versionné, ou accès d'administration Grafana joignable hors de la machine.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Tir en cours | `tests/load/run.sh` | p95, p99, débit et erreurs mis à jour en direct face aux lignes de 200 ms et 800 req/s | — |
| Cible absente | `recommendation-service-load` arrêté | cible `down` dans Prometheus | Prometheus reste sain |
| Accès par edge | `GET /actuator/prometheus` sur edge | 404 | — |

</frozen-after-approval>

## Code Map

- `services/recommendation-service/pom.xml` -- ajouter `micrometer-registry-prometheus` (version du parent Spring Boot 4.1.3).
- `.../src/main/resources/application.yml` -- exposition `health,metrics` ; `management.metrics.distribution` à régler.
- `.../src/test/.../ManagementEndpointsTest.java` -- vérifie `metrics` sur 8081 et le 404 sur le port applicatif : à étendre.
- `.../adapters/out/kafka/KafkaBedReservationPublisher.java` -- `medhead_reservation_publish_failures_total`, modèle de métrique métier, inchangé.
- `compose.yaml` -- `recommendation-service-load` et projet `medhead-load` de la story 1 ; `backend` est `internal: true` (Grafana doit être sur un autre réseau pour publier son port).
- `infra/edge/nginx.conf` -- `location ^~ /actuator { return 404; }` couvre déjà `/actuator/prometheus`.
- `tests/e2e/smoke.spec.ts` -- chemins en 404 par edge.
- `.github/workflows/ci.yml` -- contrôle « seul edge publie un port », profil `app` seul (inchangé).

## Tasks & Acceptance

**Execution:**
- [x] `pom.xml`, `application.yml` -- registre Prometheus, endpoint `prometheus`, histogramme et `slo` de `http.server.requests` -- AD-15.
- [x] `ManagementEndpointsTest.java` -- `/actuator/prometheus` : 200 sur 8081 avec `http_server_requests_seconds_bucket{…le="0.2"…}` et `medhead_reservation_publish_failures_total` ; 404 sur le port applicatif.
- [x] `infra/prometheus/prometheus.yml` -- collecte de `recommendation-service-load:8081/actuator/prometheus` toutes les 5 s.
- [x] `infra/grafana/provisioning/` + tableau de bord JSON -- source Prometheus à `uid` fixe, tableau non modifiable, panneaux des Décisions, lignes de seuil.
- [x] `compose.yaml` -- `prometheus` et `grafana` en profil `observability`, images épinglées, configuration montée en lecture seule, `healthcheck`, `restart` ; réseau `observability` ; Prometheus sur `backend` + `observability`, Grafana sur `observability` seul, port `127.0.0.1:${MEDHEAD_GRAFANA_PORT:-3000}`.
- [x] `tests/load/run.sh` -- ajouter `--profile observability` ; afficher l'adresse du tableau de bord.
- [x] `.env.example` -- `MEDHEAD_GRAFANA_PORT` commenté.
- [x] `tests/e2e/smoke.spec.ts` -- ajouter `/actuator/prometheus` aux chemins en 404.
- [x] `readme.md` -- section « Tenue en charge » : ouvrir le tableau pendant le tir (ou après avec `--keep`), lire les panneaux ; seul ce service est supervisé, et pourquoi.

**Acceptance Criteria:**
- Given `tests/load/run.sh` lancé, when le palier tourne, then le tableau provisionné affiche en direct p95, p99, débit et erreurs face aux seuils ; capture jointe à la PR.
- Given la pile `--profile app` seule, when le job « Tests E2E » s'exécute, then il est vert : 404 par edge, seul edge publie un port.
- Given un démarrage à neuf de `medhead-load`, when Grafana est prêt, then source et tableau sont présents sans action manuelle.

## Implementation Notes

- Images `prom/prometheus:v3.13.7` et `grafana/grafana:13.4.1` confirmées par `docker pull` (2026-12-29) ; l'image Grafana pèse 2,0 Go.
- `ManagementEndpointsTest` : une requête sur le port applicatif (`/api/v1/specialties`) crée d'abord la mesure `http.server.requests`, puis le test attend `/actuator/prometheus` (bucket `le="0.2"` et `medhead_reservation_publish_failures_total{service="recommendation-service"}`) ; le 404 sur le port applicatif est vérifié pour `/actuator/metrics` et `/actuator/prometheus`.
- Source Prometheus provisionnée avec l'uid `medhead-prometheus`, tableau `medhead-tenue-en-charge` (dossier MedHead, `editable: false`, fournisseur `allowUiUpdates: false`, `disableDeletion: true`), aussi tableau d'accueil (`GF_DASHBOARDS_DEFAULT_HOME_DASHBOARD_PATH`).
- Erreurs : `(… or vector(0)) / sum(rate(…_count[30s]))` pour afficher 0 % plutôt que « No data » sans aucune 5xx. Ligne de seuil à 1 % ajoutée sur les panneaux d'erreurs (critère R1), en plus des lignes 200 ms et 800 req/s des Décisions.
- Grafana : en plus de l'anonyme Viewer et du formulaire désactivé, `GF_AUTH_BASIC_ENABLED=false` (le compte admin par défaut n'est joignable ni par formulaire ni par l'API en authentification basique), inscription, rapports d'usage, vérification de mises à jour et fil d'actualités désactivés. Aucun volume de données : rien à garder entre deux tirs, tout vient du provisionnement.
- Le réseau `observability` n'est pas interne (sinon pas de port publié) ; Compose ne le crée que si un service du profil `observability` démarre : `docker compose --profile app config` ne liste toujours que `edge` et `backend`, et seul `edge` publie un port.
- `run.sh` démarre Grafana (et Prometheus par dépendance) avant l'instance mesurée et affiche l'adresse réelle (`compose port grafana 3000`). Le `--profile observability` est ajouté à la fonction `compose`, donc aussi au `down -v` final.
- Correction au passage : `usage()` de `run.sh` (`sed -n '2,15p'`) affichait aussi la ligne `set -euo pipefail` ; l'en-tête ayant gagné une ligne, la plage reste `2,15` et n'affiche plus que l'aide.
- Les requêtes refusées par Spring Security avant le routage (401 sans jeton) n'ont pas le gabarit d'URI `/api/v1/recommendations` dans `http.server.requests` : elles n'apparaissent pas dans le panneau 4xx. Sans effet sur le tir (jeton valide, `run.sh` arrête le tir au premier 401/403).
- Readme : la phrase sur le futur `medhead_reservation_publish_failures_total` (section epic recommandation) est mise à jour, l'arborescence d'`infra/` mentionne `prometheus/` et `grafana/`.
- Surprise au premier démarrage : monter tout `infra/grafana/provisioning` masquait les dossiers `plugins` et `alerting` de l'image, et Grafana journalisait deux erreurs de provisionnement. Seuls `datasources/` et `dashboards/` sont désormais montés, un à un : plus aucune erreur.
- La commande de vérification `logs grafana | grep -iE "provision.*(error|fail)"` attrape aussi la ligne d'information `featuremgmt` (noms de bascules `…ProvisionedLBACRules…` et `…QueryErrorsUI…`) : faux positif, à écarter avec `grep -v featuremgmt`.
- Premier essai de capture : l'échelle automatique cachait la ligne de 800 req/s (débit bien inférieur) et étirait l'axe des erreurs. `axisSoftMax` par panneau (0,3 s, 900 req/s, 5 %) : les lignes de seuil restent visibles, l'axe s'agrandit si la valeur les dépasse.
- `docker compose -p medhead-load down -v`, sans profil, supprime bien tous les conteneurs, réseaux et volumes du projet (vérifié).
- Vérification (2026-12-29) : `./mvnw -pl services/recommendation-service verify` vert (`ManagementEndpointsTest` : 3 tests) ; deux tirs courts `run.sh --keep` (50 req/s) : cible `up` dans Prometheus, `/api/search` liste le tableau (`provisioned`, `canEdit: false`), aucune erreur de provisionnement ; cible `down` après arrêt de `recommendation-service-load`, Prometheus et Grafana restent `healthy` ; authentification basique `admin:admin` refusée (403). Pile `app` dans un projet à part (`medheadcheck`, port 18443, images du jour) : `/actuator/prometheus` répond 404 par edge et 200 sur 8081 dans le conteneur, seul `edge` publie un port, `smoke.spec.ts` vert (4 tests). Le premier tir, joué sur une machine saturée (charge ~30, disque à 98 %, attente E/S 36 %), a donné des latences de plusieurs secondes : chiffres sans valeur, seule la supervision était vérifiée ; le second (p99 39 ms côté JMeter) a servi à la capture. `gh pr checks` non joué (aucune PR ouverte par l'agent).

## Plan Change Log

## Review Triage Log

### 2026-12-29 — Review pass
- verdicts: 5 findings — high 0, medium 0, low 3, false 2, maybe-false 0
- findings:
  - `[false]` `[reject]` AC1 « capture jointe à la PR » non rempli, `gh pr checks` non joué — la capture existe (prise pendant le palier du second tir court) et se joint à la PR, ouverte après le build ; `gh pr checks` se joue sur la PR.
  - `[low]` `[patch]` Port de Grafana publié : exception à AD-11 non consignée hors du plan — note datée (2026-12-29) ajoutée sous la règle d'AD-11 dans l'architecture, règle inchangée.
  - `[false]` `[reject]` Le compte admin par défaut resterait joignable par `POST /login` malgré le formulaire désactivé — vérifié sur un Grafana 13.4.1 jetable avec la même configuration : `POST /login` `admin:admin` répond 400 `auth.client.notConfigured` (connexion par mot de passe désactivée avec `GF_AUTH_BASIC_ENABLED=false`), la phrase du readme est exacte.
  - `[low]` `[patch]` Readme « Machine des mesures » n'énumère pas Prometheus et Grafana, désormais toujours démarrés — ajoutés à la liste.
  - `[low]` `[patch]` Échec du démarrage de Grafana (port pris) : erreur Compose brute sans indice — `|| die` qui nomme Grafana et `MEDHEAD_GRAFANA_PORT` ; message sans numéro de port (`run.sh` ne lit pas `.env`).

## Verification

**Commands:**
- `./mvnw -pl services/recommendation-service verify` -- expected: vert, dont `ManagementEndpointsTest`.
- `tests/load/run.sh --keep` -- expected: rapport produit ; puis `docker compose -p medhead-load exec prometheus wget -qO- http://localhost:9090/api/v1/targets` -- expected: `recommendation-service-load` en `"health":"up"`.
- `curl -s http://127.0.0.1:${MEDHEAD_GRAFANA_PORT:-3000}/api/search` -- expected: tableau listé ; `docker compose -p medhead-load logs grafana | grep -iE "provision.*(error|fail)"` -- expected: rien. Puis `docker compose -p medhead-load down -v`.
- `curl -sk -o /dev/null -w '%{http_code}' https://localhost:${MEDHEAD_EDGE_PORT:-443}/actuator/prometheus` sur la pile `app` -- expected: `404`.
- `cd tests/e2e && npx playwright test smoke.spec.ts` sur la pile `app` -- expected: vert.
- `gh pr checks` -- expected: tous verts.

**Manual checks:**
- Pendant le palier, les panneaux bougent en direct face aux deux seuils.

## Auto Run Result

- **Résumé :** `recommendation-service` exporte `/actuator/prometheus` sur 8081 (histogramme et seuil 200 ms sur `http.server.requests`) ; profil `observability` (Prometheus 3.13.7, Grafana 13.4.1) démarré par `run.sh` dans `medhead-load`, source et tableau provisionnés, Grafana sur 127.0.0.1 en lecteur anonyme.
- **Fichiers :** `pom.xml`, `application.yml` (registre et histogramme) ; `ManagementEndpointsTest.java` (export et 404) ; `infra/prometheus/prometheus.yml` ; `infra/grafana/provisioning/{datasources,dashboards}/`, `infra/grafana/dashboards/tenue-en-charge.json` ; `compose.yaml` (services et réseau `observability`) ; `tests/load/run.sh` (profil, adresse, échec explicite) ; `.env.example` ; `tests/e2e/smoke.spec.ts` ; `readme.md` ; architecture (note AD-11).
- **Revue (quick) :** 5 constats — 3 corrigés (low), 0 reporté, 2 rejetés (faux : capture jointe à la PR ; `POST /login` refusé, vérifié).
- **Relecture de suivi recommandée :** non (aucun constat high, aucun medium corrigé).
- **Vérification :** `./mvnw -pl services/recommendation-service verify` vert ; deux tirs courts `run.sh --keep` (cible `up`, tableau provisionné, aucune erreur de provisionnement, cible `down` à l'arrêt de l'instance) ; pile `app` à part (`medheadcheck`, 18443) : 404 par edge, seul edge publie, `smoke.spec.ts` vert ; liste des services du profil `app` identique avant/après ; `bash -n` après corrections. Tir complet à 800 req/s non joué (story 6).
- **Risques résiduels :** disque de la machine à 97 % (image Grafana 2 Go) ; Prometheus et Grafana partagent les CPU de l'instance mesurée pendant le tir.
