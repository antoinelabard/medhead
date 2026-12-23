---
title: "Un premier tir JMeter mesure la PoC telle quelle"
type: feature
ticket: '1'
created: '2026-12-23'
status: built
baseline_revision: '8dfa25b7aaecbc286415254060e164987b0c7f43'
route: full
route_source: auto
risk: high
review: thorough
review_source: pinned
followup_review_recommended: true
lenses_ran: [blind-hunter, edge-case-hunter, verification-gap, intent-alignment]
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/initiative-medhead-poc/tickets/epic-tenue-en-charge/epic-tenue-en-charge.md'
  - '{project-root}/_bmad-output/initiative-medhead-plateforme/architecture-medhead-plateforme/architecture-medhead-plateforme.md'
deferred:
  - summary: >-
      Les limites AD-16 du profil load (2 CPU, 1 Go, backend seul, aucun port) ne sont vérifiées par aucune étape de CI.
    evidence: |-
      La CI ne lance que le profil app ; une modification de recommendation-service passerait par l'ancre dans l'instance mesurée sans alerte. Correctif : étape docker compose --profile load config + jq dans le job E2E.
    location: >-
      compose.yaml (recommendation-service-load, jmeter)
    severity: medium
  - summary: >-
      La CI ne relance ni le générateur de load-2000.json (git diff --exit-code) ni shellcheck sur tests/load/run.sh.
    evidence: |-
      Reproductibilité du jeu vérifiée à la main seulement ; un changement de bbox.json ou du référentiel laisserait un jeu périmé.
    location: >-
      .github/workflows/ci.yml
    severity: low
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

- Premier tir complet (2026-12-23, `tests/load/run.sh`, montée 120 s, palier 300 s, hôte 4 CPU / 15 Go partagé avec la pile de démo `medhead` démarrée) : palier de 238 115 requêtes, débit 799,9 req/s, p95 175 ms, p99 354 ms, 0,00 % d'erreurs HTTP ; `degraded` 231 417 (97 %), `not-requested` 22 304 (9,4 %). Critère non tenu. Les réponses `degraded` (vol d'oiseau, plus rapides) dominent dès ~300 req/s : la latence routière réelle est masquée ; pistes pour les stories 3 et 6 (OSRM et disjoncteur sous charge, envoi Kafka dans les 50 ms). Rapport local : `tests/load/results/20261223T175122Z/report/index.html` (non versionné).
- À 50 req/s (tir court de contrôle) : p99 54 ms, aucune `degraded`, aucune `not-requested`.
- `recommendation-service-load` a frôlé sa limite mémoire (≈ 967 Mo / 1 Go relevés pendant un tir) : à surveiller avec la supervision (story 2).
- Isolement vérifié : après les tirs, `docker compose -p medhead-load ps -a` vide, aucun volume `medhead-load_*` ; conteneurs (mêmes identifiants et dates de création), volumes et images `:local` du projet `medhead` inchangés.
- Garde-fou de `run.sh` : recherche du secret (lu dans `.env` par le script, jamais affiché) et de tout JWT dans le dossier de résultats, à chaque sortie ; aucune occurrence sur les tirs joués.
- `java tests/load/generate-load-fixtures.java` relancé deux fois : fichier identique (même somme MD5). `ScenarioFixtureTest` vert avec `load-2000.json`. `docker compose --profile app config` : seule différence, `load` ajouté aux profils des six services partagés.

## Plan Change Log

- Syntaxe du modèle ouvert : `random_arrivals(…)` (pluriel) ; `random_arrival(…)` des Design Notes est refusé par le parseur de JMeter 5.6.3, et l'échec est silencieux en mode non-GUI (aucun échantillon, JVM arrêtée avec le code 0). `run.sh` échoue désormais explicitement sans requête de recommandation jouée.
- Images du projet `medhead-load` étiquetées `load` (`MEDHEAD_IMAGE_TAG=load` fixé par `run.sh`) : la construction pour le tir ne réétiquette pas les images `:local` de la pile de démo.
- `recommendation-service-load` reprend la définition de `recommendation-service` par une ancre YAML (`<<: *recommendation-service`), profils et limites surchargés.
- Conteneur `jmeter` : `sysctls` `net.ipv4.tcp_tw_reuse=1` et plage de ports 1024-65535. Sans eux, le modèle ouvert (une connexion par arrivée) épuisait les ports éphémères du client vers 500 req/s (`BindException`, 20 % d'erreurs, puis fils accumulés jusqu'à la limite de PID du conteneur et JMeter bloqué) : erreur du client, pas du service.
- Délai de réponse du client 5 s (connexion 2 s) : borne les fils du modèle ouvert quand le service sature ; toute réponse au-delà est hors critère de toute façon.
- `run.sh` : JMeter lancé détaché avec chien de garde (montée + palier + 3 min, puis StopTestNow, puis SIGTERM à la JVM pour vider les résultats) ; les résumés de JMeter restent affichés. Critère affiché complété par « débit visé atteint à 5 % près », sans quoi un client saturé pourrait afficher un critère tenu.
- Plan JMeter : un 401/403 de l'instance mesurée arrête le tir (StopTestNow, un seul message au journal) ; `run.sh` le détecte et ne produit pas de rapport. Observé en vrai : poste mis en veille 2 h pendant un tir, jeton expiré à la reprise, tir arrêté avec le message attendu.
- Journal de JMeter : `org.apache.jmeter.threads` en WARN (le modèle ouvert journalisait plusieurs lignes par arrivée, 185 Mo sur un tir).
- Suites de la revue : `run.sh` refuse montée + palier > 1 740 s (jeton de 1 800 s demandé une fois) ; `recommendation-service-load` en `restart: "no"` et état de l'instance (OOMKilled, redémarrages, arrêt) relevé après le tir, verdict « NON tenu » avec le motif ; `run.txt` (commit, arguments, processeurs, mémoire, conteneurs actifs) dans chaque dossier de résultats ; secret lu sur la seule ligne `MEDHEAD_KEYCLOAK_LOAD_TEST_SECRET=` de `.env` (sans l'exécuter, guillemets retirés, l'environnement primant) ; résumé en échec explicite sans entrée Total, p95/p99 de la ligne nominale `recommendation` affichés ; début du palier pris au début du test (début de la demande de jeton, origine du calendrier du modèle ouvert : les arrivées dues pendant le setUp partent aussitôt, donc ni la fin du setUp ni la première requête ne conviennent) + montée, palier incomplet (< 90 % de palier × débit) signalé et compté comme critère non tenu ; garantie du générateur énoncée à 20 hôpitaux par spécialité (25 avec les 80 codes actuels) ; `ScenarioFixtureTest` vérifie le référentiel pour tous les jeux et les 20 hôpitaux par spécialité de `load-2000` ; readme et plan JMeter : une connexion TCP par requête dans le modèle ouvert, conseil d'arrêter la pile de démo pour une mesure.
- Calendrier du modèle ouvert terminé par `pause(10 s)` (hors fenêtre du rapport) : sans elle, JMeter interrompt les requêtes en vol à la fin du palier (`SocketException: Socket closed` comptées en erreurs dans la dernière seconde).

## Review Triage Log

### 2026-12-23 — Review pass
- verdicts: 28 findings — high 0, medium 4, low 14, false 4, maybe-false 0 (6 rejets de constats descriptifs ou par conception comptés dans false/low)
- findings:
  - `[low]` `[patch]` (intent) p95/p99 de tête mêlent les réponses degraded — un tir valide n'en a aucune ; patch : p95/p99 du libellé nominal affichés, readme précisé.
  - `[false]` `[reject]` (intent) pas de rapport sur échec de préparation (secret, outbox, jeton) — « quel que soit le résultat » vise le résultat de mesure ; un rapport sans tir valide tromperait.
  - `[false]` `[reject]` (intent) `load-2000.json` absent du diff relu — exclu du diff de revue pour sa taille seulement ; fichier ajouté à l'index, vérifié par `ScenarioFixtureTest` et par relance du générateur (identique).
  - `[low]` `[reject]` (intent) aucun contrôle automatique du rapport — par conception, aucun tir en CI (Decision 2026-11-23) ; tirs consignés dans Implementation Notes, tir court rejoué par l'orchestrateur.
  - `[low]` `[patch]` (intent) durée du jeton dépassable — groupé avec le constat blind 1.
  - `[false]` `[reject]` (intent) ajouts hors périmètre (`--keep`, chien de garde, sysctls…) — consignés au Plan Change Log, aucun n'optimise le service.
  - `[medium]` `[patch]` (verification-gap) `load-2000.json` non contrôlé contre le référentiel ni par couverture — tests ajoutés dans `ScenarioFixtureTest`.
  - `[medium]` `[defer]` (verification-gap) limites AD-16 du profil load non vérifiées en CI — nouvelle étape de CI hors du plan ; reporté.
  - `[low]` `[patch]` (verification-gap, autre) 25 promis contre 20 contrôlé — groupé ; textes alignés sur la garantie contrôlée.
  - `[low]` `[patch]` (blind) `--ramp-up` + `--hold` au-delà des 1800 s du jeton — refus avant construction, readme.
  - `[medium]` `[patch]` (blind) arrêt mémoire ou redémarrage de l'instance mesurée non détecté (967 Mo / 1 Go observés) — `restart: "no"` et contrôle `docker inspect` après le tir, verdict non tenu.
  - `[low]` `[patch]` (blind) environnement du tir non consigné, démo laissée démarrée — `run.txt` (commit, arguments, CPU, mémoire, conteneurs) et conseil du readme.
  - `[medium]` `[patch]` (blind) `.env` exécuté comme du shell pour lire le secret — lecture de la seule ligne.
  - `[low]` `[patch]` (blind) résumé dépendant de la mise en page de `statistics.json` — échec explicite sans entrée Total ; le libellé par chaîne littérale reste (sortie Jackson compacte de Spring, stable).
  - `[low]` `[patch]` (blind) 25 contre 20 — groupé.
  - `[low]` `[defer]` (blind) CI ne relance ni le générateur ni shellcheck — nouvelle étape de CI hors du plan ; reporté.
  - `[low]` `[reject]` (blind) tenue du plan (cases, Design Notes `random_arrival`) — correction du plan lui-même, exclue par la règle de tri ; l'écart est consigné au Plan Change Log.
  - `[low]` `[patch]` (blind) fenêtre du palier décalée, arrêt précoce non signalé — groupé avec edge 9 ; début pris sur le premier échantillon, alerte sous 90 % des échantillons attendus.
  - `[low]` `[patch]` (blind) une connexion TCP par requête non dite — phrase au readme et au plan JMeter ; la story 6 tranche.
  - `[low]` `[patch]` (edge) durée du jeton — groupé.
  - `[low]` `[reject]` (edge) 200 sans `access_token` → message trompeur — Keycloak ne le renvoie pas ; garde ajoutée inutilement.
  - `[low]` `[reject]` (edge) faux positif du garde-fou sur un secret court — secrets générés de 48 caractères hexadécimaux.
  - `[low]` `[reject]` (edge) deux tirs simultanés — usage improbable sur un poste, verrou superflu.
  - `[low]` `[reject]` (edge) dossiers de résultats vides accumulés — dossier ignoré par git, cosmétique.
  - `[low]` `[reject]` (edge) `date -d` absent hors GNU — readme : Linux ; garde superflue.
  - `[low]` `[reject]` (edge) hôte de moins de 2 CPU — erreur Docker explicite ; garde superflue.
  - `[low]` `[patch]` (edge) 25 contre 20 — groupé.
  - `[low]` `[patch]` (edge) début du palier — groupé avec blind.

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

## Auto Run Result

- **Résumé :** dispositif de tir livré, sans optimisation : jeu `load-2000` généré (graine fixe), profil Compose `load` lancé dans le projet `medhead-load` isolé (instance `recommendation-service-load` 2 CPU / 1 Go, `jmeter`), plan JMeter à modèle ouvert, `tests/load/run.sh` (rapport HTML du palier, verdict, garde-fous), section du readme.
- **Fichiers :** `compose.yaml` (profils `app, load` des services partagés, `recommendation-service-load`, `jmeter`, volume `load-results`) ; `tests/load/Dockerfile`, `generate-load-fixtures.java`, `recommendation.jmx`, `run.sh` ; `contracts/fixtures/load-2000.json` ; `ScenarioFixtureTest` (référentiel pour tous les jeux, couverture de `load-2000`) ; `.gitignore` ; `readme.md`.
- **Revue :** 28 constats ; 9 entrées corrigées (3 medium : référentiel de `load-2000` non testé, arrêt mémoire non détecté, `.env` exécuté ; 6 low) ; 2 reportées (contrôles de CI) ; rejets motivés dans le Review Triage Log. Écart assumé sur la correction du début de palier : ancré sur le début du test (planification du modèle ouvert), alerte sous 90 % des échantillons attendus en place.
- **Relecture de suivi recommandée : true** — 3 entrées medium corrigées ; risque non vérifié : la détection d'un arrêt mémoire ou d'un redémarrage de l'instance mesurée n'a jamais été déclenchée pour de vrai.
- **Vérifications :** `ScenarioFixtureTest` 4/4 ; générateur relancé, fichier identique ; services du profil `app` inchangés ; `bash -n` ; refus d'un tir au-delà de la durée du jeton ; tir complet de l'implémenteur (800 req/s : p95 175 ms, p99 354 ms, 97 % degraded, 9,4 % not-requested, critère non tenu) ; tirs courts de l'orchestrateur à 50 req/s avant et après correction (rapport produit, `run.txt` sans secret, `medhead-load` supprimé, pile `medhead` inchangée ; le second montre 163 réponses degraded à froid).
- **Risques résiduels :** tirs sur un poste partagé (chiffres dépendants de la machine) ; une connexion TCP par requête (story 6) ; réponses degraded dès le démarrage (story 3).
