---
title: 'Refactor sweep'
type: refactor
ticket: '7'
created: '2027-01-02'
status: ready-for-dev
baseline_revision: ''
route: full
route_source: auto
risk: low
review: ''
review_source: ''
lenses_ran: []
review_loop_iteration: 0
followup_review_recommended: false
context:
  - '{project-root}/_bmad-output/initiative-medhead-poc/tickets/epic-tenue-en-charge/epic-tenue-en-charge.md'
  - '{project-root}/_bmad-output/initiative-medhead-poc/tickets/epic-tenue-en-charge/tickets/story-l-instance-tient-800-requetes-par-seconde-sous-200-ms-plan.md'
deferred: []
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Les stories 1 à 6, 8 à 11 ont laissé des reports et de la dette propres à l'epic. Surtout, les relevés qui fondent le diagnostic de la story 6 ont été faits par des scripts hors dépôt : le tir qui doit rejouer R8 sur une machine plus puissante (décision du 2027-01-02) ne peut pas les reproduire. L'epic ne peut se clore sans les traiter ou les reporter explicitement.

**Approach:** Nettoyage sans comportement nouveau des services, dans cet ordre :
1. **Relevés versionnés** : option `--sample` de `tests/load/run.sh`. Elle relève toutes les 15 s, du début de JMeter à 5 min après sa fin :
   - le retard du groupe `hospital-registry` ;
   - les lignes d'outbox non relayées ;
   - `cpu.stat`, `cpu.pressure` et la mémoire du conteneur de l'instance mesurée ;
   - la pression CPU de la machine.

   Elle lance aussi une sonde d'OSRM au milieu du palier : 200 appels `table` dans le conteneur `routing-service`, p50, p95, p99 et max. Sorties dans le dossier du tir, et la synthèse des maxima dans `run.txt`. Sans `--sample`, le tir est inchangé. Point de départ possible : `/tmp/claude-1000/s/371063898156/scratchpad/shot3.sh` et `osrmprobe.sh` (hors dépôt, peut-être effacés : réécrire au besoin).
2. **Tests du client OSRM** : les tests de `OsrmTravelDistanceTest` qui montent chacun leur `HttpServer` et leur adaptateur partagent une aide commune (gestionnaire, délai). Aucun cas retiré ni affaibli.
3. **Dette de l'epic** : relire les fichiers Java, `run.sh` et `compose.yaml` modifiés par l'epic (`git diff 50e3b23..develop`, hors `_bmad-output`). Retirer le code mort, la duplication évidente et les commentaires périmés introduits par l'epic. Chaque retrait est consigné dans les Implementation Notes.
4. **Documentation** :
   - section « Tenue en charge » du readme alignée sur R1 renégocié (mesure honnête, 800 req/s à remesurer), avec l'option `--sample` ;
   - `deferred-work.md` : l'entrée « scripts de relevé hors dépôt » passe en « Traités ».
   - Chaque autre entrée ouverte de l'epic est traitée ou explicitement reportée, avec une ligne de motif.

</frozen-after-approval>

## Boundaries & Constraints

**Always:**
- `./mvnw -B verify` vert pour les modules touchés.
- Un tir par défaut avec `--sample` (démo arrêtée puis relancée, `docker compose -p medhead-load --profile load --profile observability down -v` après) montre les relevés dans le dossier du tir et dans `run.txt`.
- Le coût du relevé reste hors de l'instance mesurée et il est consigné.

**Never:**
- Changer le comportement d'un service, les seuils, les limites de l'instance, le plan JMeter ou la CI.
- Toucher `infra/osrm/`.
- Lire un secret (`.env`, conteneurs) : `psql` sans mot de passe dans le conteneur, comme à la story 6.
- `down` de la pile de démonstration.

## Tasks & Acceptance

**Execution:**
- [ ] `tests/load/run.sh`, readme -- option `--sample` et ses sorties ; tir de contrôle consigné.
- [ ] `OsrmTravelDistanceTest.java` -- aide commune, mêmes cas.
- [ ] Fichiers de l'epic -- code mort, duplication, commentaires périmés ; chaque retrait noté.
- [ ] readme, `deferred-work.md` -- R1 renégocié, reports traités ou reportés.

**Acceptance Criteria:**
- Given un tir `tests/load/run.sh --sample`, when il se termine, then le dossier du tir contient les relevés de retard, d'outbox, de CPU et la sonde OSRM, et `run.txt` leur synthèse ; sans `--sample`, rien ne change.
- Given la PR, when la CI tourne, then tous les checks sont verts, E2E compris.

## Verification

**Commands:**
- `./mvnw -B -pl services/recommendation-service verify` -- expected: vert, même nombre de tests ou plus.
- `docker compose -p medhead stop` ; `tests/load/run.sh --sample` ; `docker compose -p medhead start` -- expected: relevés présents.
- `gh pr checks` -- expected: tous verts.
