---
title: "Grafana montre la charge en direct"
type: feature
ticket: '2'
created: '2026-12-23'
status: ready-for-dev
baseline_revision: ''
route: full
route_source: auto
risk: medium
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
- [ ] `pom.xml`, `application.yml` -- registre Prometheus, endpoint `prometheus`, histogramme et `slo` de `http.server.requests` -- AD-15.
- [ ] `ManagementEndpointsTest.java` -- `/actuator/prometheus` : 200 sur 8081 avec `http_server_requests_seconds_bucket{…le="0.2"…}` et `medhead_reservation_publish_failures_total` ; 404 sur le port applicatif.
- [ ] `infra/prometheus/prometheus.yml` -- collecte de `recommendation-service-load:8081/actuator/prometheus` toutes les 5 s.
- [ ] `infra/grafana/provisioning/` + tableau de bord JSON -- source Prometheus à `uid` fixe, tableau non modifiable, panneaux des Décisions, lignes de seuil.
- [ ] `compose.yaml` -- `prometheus` et `grafana` en profil `observability`, images épinglées, configuration montée en lecture seule, `healthcheck`, `restart` ; réseau `observability` ; Prometheus sur `backend` + `observability`, Grafana sur `observability` seul, port `127.0.0.1:${MEDHEAD_GRAFANA_PORT:-3000}`.
- [ ] `tests/load/run.sh` -- ajouter `--profile observability` ; afficher l'adresse du tableau de bord.
- [ ] `.env.example` -- `MEDHEAD_GRAFANA_PORT` commenté.
- [ ] `tests/e2e/smoke.spec.ts` -- ajouter `/actuator/prometheus` aux chemins en 404.
- [ ] `readme.md` -- section « Tenue en charge » : ouvrir le tableau pendant le tir (ou après avec `--keep`), lire les panneaux ; seul ce service est supervisé, et pourquoi.

**Acceptance Criteria:**
- Given `tests/load/run.sh` lancé, when le palier tourne, then le tableau provisionné affiche en direct p95, p99, débit et erreurs face aux seuils ; capture jointe à la PR.
- Given la pile `--profile app` seule, when le job « Tests E2E » s'exécute, then il est vert : 404 par edge, seul edge publie un port.
- Given un démarrage à neuf de `medhead-load`, when Grafana est prêt, then source et tableau sont présents sans action manuelle.

## Implementation Notes

## Plan Change Log

## Review Triage Log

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
