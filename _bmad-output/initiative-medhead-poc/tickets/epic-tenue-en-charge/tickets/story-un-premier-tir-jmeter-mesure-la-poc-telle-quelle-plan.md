---
title: "Un premier tir JMeter mesure la PoC telle quelle"
type: feature
ticket: '1'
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

**Problem:** Rien ne mesure la tenue en charge : ni jeu `load-2000`, ni profil `load`, ni plan JMeter, ni `tests/load/` (epic R1).

**Approach:** Traceur sans optimisation : générateur à graine fixe de `load-2000.json` ; instance `recommendation-service-load` limitée à 2 CPU / 1 Go sur `backend` ; plan JMeter 5.6.3 versionné (montée puis palier de 800 req/s) ; la commande `tests/load/run.sh` produit le rapport HTML, quel que soit le résultat.

**Décisions (2026-12-23) :**
- JMeter tourne dans un conteneur `jmeter` du profil `load`, sur `backend`.
- Montée 2 min, palier 5 min, paramétrables.
- Instance mesurée : service distinct `recommendation-service-load` (profil `load`, `cpus: 2`, `mem_limit: 1g`) ; `recommendation-service` reste celui d'`edge`.
- Isolement : le tir tourne dans un projet Compose à part, `medhead-load` (`-p medhead-load`, volumes propres, ni `edge` ni `frontend`), supprimé par `down -v` en fin de tir. La pile de démo (projet `medhead`) n'est jamais touchée.
- `load-2000` : graine `20261221`, 5 à 50 lits, 3 à 8 spécialités par hôpital, chaque spécialité offerte par au moins 20 hôpitaux.
- Résultats dans `tests/load/results/<horodatage>/`, ignorés par git ; le rapport versionné vient avec la story 6.

## Boundaries & Constraints

**Always:**
- AD-16 : une seule instance mesurée, jointe sur `backend`, jamais par `edge` ; jeux `scenario` et `load-2000` ; remise des lits active ; jeton `medhead-load-test` obtenu une fois au début (30 min, le tir y tient). Jusqu'à la story 5, ce client vient de l'import du realm.
- AD-18 : `load-2000.json` sans `hospitalId`, codes uniques, positions dans `bbox.json`, spécialités du référentiel, importé par le `FixtureLoader` existant ; même graine, même fichier.
- Requêtes variées (spécialités, positions dans l'emprise) ; toute spécialité demandée est offerte par le jeu.
- AD-8 : `degraded` et `not-requested` comptés à part dans le rapport, pas comme erreurs HTTP.
- Secret lu dans `.env` ; ni secret ni jeton dans les sorties, les résultats ou un fichier versionné.
- La pile `--profile app` (jeux, lits, services) est inchangée.

**Never:** optimisation, changement des délais (accusé 50 ms, OSRM) ; préchauffage (story 3) ; Prometheus/Grafana (story 2) ; purge de l'outbox (story 4) ; client Keycloak réservé au profil `load` (story 5) ; tir en CI ; rapport final versionné (story 6).

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Tir nominal | projet `medhead-load` prêt | rapport du palier : p95, p99, débit, erreurs, comptes `degraded` et `not-requested` ; projet supprimé | — |
| Critère non tenu | p99 > 200 ms ou erreurs > 1 % | rapport produit quand même | chiffres non masqués |
| Relais en cours | outbox du registre non vidée | tir pas encore lancé | attente bornée, puis échec explicite |
| Secret absent | variable vide | aucun tir | message nommant la variable |
| Jeton refusé | 401/403 | tir arrêté tôt | message explicite, pas de rapport trompeur |

</frozen-after-approval>

## Code Map

- `compose.yaml` -- tout est en profil `app` ; `backend` est `internal: true`. `hospital-registry` lit `MEDHEAD_HOSPITAL_REGISTRY_FIXTURES` et `..._BED_REPLENISH` (`false` par défaut).
- `services/hospital-registry/.../adapters/in/fixtures/FixtureLoader.java` -- import strict, réutilisé ; le Dockerfile copie déjà `contracts/fixtures/` dans `/app/fixtures/`.
- `.../fixtures/ScenarioFixtureTest.java` -- valide déjà tout jeu du dossier, `load-2000.json` compris.
- `V1__hospitals_and_outbox.sql` -- `outbox.published_at` nul = non relayé.
- `contracts/fixtures/bbox.json`, `contracts/reference/specialties.json` (80 codes), `contracts/openapi/medhead-api.yaml` (`POST /api/v1/recommendations`, `degraded`, `reservation`).
- `infra/keycloak/medhead-realm.json` -- `medhead-load-test` : ne pas modifier (story 5).
- `readme.md` -- section « Tenue en charge », aujourd'hui « À compléter ».

## Tasks & Acceptance

**Execution:**
- [ ] `tests/load/generate-load-fixtures.java` -- générateur sans dépendance (`java` en fichier source), paramètres des Décisions -- AD-18.
- [ ] `contracts/fixtures/load-2000.json` -- jeu généré, versionné.
- [ ] `compose.yaml` -- `kafka`, `kafka-init`, `postgres`, `keycloak`, `routing-service`, `hospital-registry` en `profiles: [app, load]` ; nouveaux `recommendation-service-load` et `jmeter` en profil `load` seul, sur `backend`, sans port publié.
- [ ] `tests/load/Dockerfile` -- JRE 21 épinglé, JMeter 5.6.3 vérifié par SHA-512.
- [ ] `tests/load/recommendation.jmx` -- jeton en `setUp Thread Group`, modèle ouvert montée + palier, libellés distincts `degraded` / `not-requested`.
- [ ] `tests/load/run.sh` -- vérifie le secret ; `docker compose -p medhead-load --profile load` avec jeux `scenario` + `load-2000` et remise des lits active ; attend le relais puis la readiness ; tir ; rapport du palier ; chemin affiché ; `down -v` en sortie (même en échec), sauf `--keep` qui laisse le projet pour inspection.
- [ ] `.gitignore` -- `tests/load/results/`.
- [ ] `readme.md` -- section « Tenue en charge » : lancer `tests/load/run.sh`, lire le rapport, machine utilisée.

**Acceptance Criteria:**
- Given `.env` rempli, when on lance `tests/load/run.sh`, then un rapport HTML JMeter donne p95, p99, débit, taux d'erreur et comptes `degraded` / `not-requested` au palier de 800 req/s, critère tenu ou non, et le projet `medhead-load` n'existe plus.
- Given le générateur relancé, when on compare, then la sortie est identique au fichier versionné.
- Given le projet `medhead-load`, when on inspecte `recommendation-service-load`, then il est limité à 2 CPU / 1 Go et seulement sur `backend`.
- Given la pile de démo lancée, when un tir s'achève, then ses conteneurs, volumes et données sont inchangés.
- Given le tir terminé, when on cherche le secret ou un jeton dans les résultats, then aucune occurrence.

## Implementation Notes

## Plan Change Log

## Review Triage Log

## Design Notes

- Débit fixe : `Open Model Thread Group` (`rate(0/s) random_arrival(…) rate(800/s) random_arrival(…)`) ; un modèle fermé masque la latence quand le service ralentit.
- Rapport du palier seul : `jmeter -g` après le tir, avec `jmeter.reportgenerator.start_date`/`end_date` et `sample_filter` (demande de jeton écartée) ; JTL en CSV sans `responseData`.
- Les variables du shell priment sur `.env` à l'interpolation : `run.sh` fixe ainsi jeux et remise des lits pour `medhead-load` seul.
- Hôte : 4 CPU, 15 Go partagés avec toute la pile ; à noter dans le readme.

## Verification

**Commands:**
- `./mvnw -B -pl services/hospital-registry test -Dtest=ScenarioFixtureTest` -- expected: vert
- `java tests/load/generate-load-fixtures.java && git diff --exit-code contracts/fixtures/load-2000.json` -- expected: aucune différence
- `docker compose --profile app config --services` -- expected: inchangé
- `tests/load/run.sh` -- expected: rapport produit, chiffres notés dans Implementation Notes ; `docker compose -p medhead-load ps -a` vide ensuite
- recherche du secret dans `tests/load/results/`, sans l'afficher -- expected: aucune occurrence
