---
title: "L'instance tient 800 requêtes par seconde sous 200 ms"
type: feature
ticket: '6'
created: '2027-01-02'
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

**Problem:** Au tir de référence de la story 9 (`tests/load/results/20270101T224540Z` : 800,2 req/s, p99 146 ms, 0 % d'erreurs), 97,7 % des réponses sont `degraded` et 2,0 % `not-requested`. Le disjoncteur OSRM est ouvert 96 % du temps (71 ouvertures) : les ~30 appels/s réellement émis dépassent souvent 80 ms (p95 284 ms), et un délai dépassé ne se déclenche qu'à ~165 ms en moyenne. OSRM lui-même est presque inactif (`routing-service` à 0 % de CPU sur 7 relevés sur 10). L'instance n'utilise que ~1,15 CPU sur 2, et son conteneur occupe 953 à 992 Mio sur 1 Go (tas utilisé ~260 Mo, Serial GC). La machine est à 325–375 % sur 400 %.

**Approach:** Lever les causes côté client, dans l'ordre du périmètre, avec un tir court ou par défaut après chaque levier, consigné, et un levier gardé seulement s'il améliore la mesure :
1. le client HTTP vers OSRM ;
2. le disjoncteur ;
3. la mémoire de la JVM ;
4. le producteur Kafka ;
5. OSRM, en dernier, seulement si la mesure le désigne.

Ensuite, tir final par défaut rejoué deux fois et rapport versionné.

**Décisions (2027-01-02) :**
- **Client OSRM :** un seul délai de 80 ms pour tout l'appel (connexion, en-têtes et corps), au lieu de deux délais de 80 ms qui s'additionnent. HTTP/1.1 explicite, sans tentative h2c vers `osrm-routed`. Connexions réutilisées et nombre borné (pool ou exécuteur dédié), réglage mesuré. Le délai de 80 ms d'AD-8 reste inchangé.
- **Disjoncteur (AD-8, F13) :**
  - seuil, fenêtre, durée d'ouverture et comptage des dépassements ne changent que si la mesure les met en cause, après la correction du client, avec une note datée dans AD-8 ;
  - les erreurs propres à une requête (`NoSegment`, 4xx) ne comptent plus s'il change (F13).
- **JVM :** mémoire totale du conteneur gardée sous 1 Go avec marge (part du tas, métaspace, piles, GC). Réglage par `JAVA_TOOL_OPTIONS` de l'image ou de `compose.yaml`, mesuré. Limites de l'instance (2 CPU, 1 Go) inchangées.
- **Producteur Kafka :** réglages qui réduisent les `not-requested`, toujours dans le délai d'accusé de 50 ms et avec `max.block.ms` aligné (AD-5).
- **OSRM :**
  - fils et ressources de `routing-service` réglés seulement si sa latence propre (appels `ok`) ou son CPU bornent le tir ;
  - CH seulement si ces réglages ne suffisent pas. L'agent prépare alors `infra/osrm/` sur une branche **sans la pousser** et s'arrête : l'utilisateur construit et publie l'image en local (le workflow ne peut plus la construire en CI), puis Compose, Testcontainers et la CI passent à cette étiquette.
- **Rapport final :**
  - versionné sous `tests/load/rapport-final/` : `statistics.json` du rapport JMeter, `run.txt` et `synthese.md`, sans `results.jtl` ni HTML ;
  - la synthèse donne :
    - les chiffres des deux tirs finaux, le début du tir et l'arriéré de l'outbox ;
    - le retard du consommateur `hospital-registry` (réserve de la story 10) ;
    - le goulot, les limites de la machine (4 CPU partagés, SSD SATA écarté par tmpfs) et le débit le plus haut tenu si le critère ne l'est pas.
  - Le readme de l'epic reprend ces chiffres.
- **Tirs :** en tmpfs (story 11), démo arrêtée et relancée par l'agent, 300 fils (story 9), `--threads` ajusté seulement si la synthèse de `run.sh` signale des fils insuffisants.

## Boundaries & Constraints

**Always:**
- AD-8 : cinq candidats, délai OSRM de 80 ms, disjoncteur présent ; AD-5 : accusé de 50 ms ; AD-15 : métriques de la story 9 inchangées, sauf correction d'un défaut.
- Instance mesurée à 2 CPU et 1 Go ; préchauffage et readiness de la story 3 ; client `medhead-load-test` au seul profil `load`.
- Chaque levier : tir avant et après, chiffres dans Implementation Notes, levier retiré s'il n'améliore rien.

**Never:**
- cache de distances, moins de candidats, délai OSRM ou délai d'accusé allongés ;
- pousser une modification de `infra/osrm/` (le push déclenche le workflow de publication) ;
- changer le profil `app` seul (ports, E2E), le plan JMeter ou les métriques de la story 9 hors défaut ;
- versionner `results.jtl` ou le rapport HTML.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| OSRM répond en 30 ms | palier de 800 req/s | réponse nominale, issue `ok` | — |
| OSRM lent | appel au-delà de 80 ms, connexion comprise | abandon à ~80 ms (pas 160), issue `timeout`, repli `degraded` | compté par le disjoncteur |
| Erreur propre à la requête | `NoSegment` ou 4xx | repli `degraded` pour cette requête | ne compte pas dans le disjoncteur (F13), si son réglage change |
| OSRM arrêté | connexion refusée | disjoncteur ouvert, `rejected`, repli immédiat | inchangé (ResilienceTest) |
| Accusé Kafka lent | au-delà de 50 ms | `not-requested` | inchangé |
| Critère hors d'atteinte | périmètre épuisé | synthèse : débit tenu, goulot, limites | story terminée sans déclarer l'epic fini |

</frozen-after-approval>

## Code Map

- `services/recommendation-service/.../adapters/out/routing/OsrmTravelDistance.java` :
  - l.70-72 : `HttpClient.newBuilder().connectTimeout(timeout)`, version par défaut (HTTP/2, h2c), `setReadTimeout(timeout)`, soit deux délais de 80 ms ;
  - l.73-83 : disjoncteur COUNT_BASED 10, minimum 5, 50 %, ouvert 5 s ;
  - `isTimeout` et minuteur de la story 9.
- `.../adapters/out/routing/RoutingProperties.java` -- délai, k, coefficient, ouverture du disjoncteur.
- `.../adapters/out/kafka/KafkaBedReservationPublisher.java` et `application.yml` l.13-25 -- producteur (`acks: all`, idempotent, `linger.ms: 0`, `max.block.ms`).
- `services/recommendation-service/Dockerfile` l.48 -- `JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"`.
- `compose.yaml` -- `recommendation-service-load` (2 CPU, 1 Go), `routing-service` (commande `osrm-routed`).
- Tests : `OsrmTravelDistanceTest`, `OsrmCircuitBreakerTest`, `OsrmContainerTest`, `ResilienceTest`, `KafkaBedReservationPublisher*Test`.
- `tests/load/run.sh` -- synthèse, 1 000 premières requêtes ; `tests/load/results/` ignoré par git.
- AD-8 dans `architecture-medhead-plateforme.md` -- note datée si le disjoncteur ou l'algorithme OSRM changent.

## Tasks & Acceptance

**Execution:**
- [ ] Client OSRM + tests -- délai unique de 80 ms, HTTP/1.1, connexions bornées ; tir consigné.
- [ ] Disjoncteur + tests + note AD-8 -- seulement si la mesure le met en cause après le client ; F13 si réglage changé.
- [ ] JVM -- mémoire du conteneur sous 1 Go avec marge ; tir consigné.
- [ ] Producteur Kafka + tests -- `not-requested` sous 1 % dans les 50 ms, si la mesure le permet.
- [ ] OSRM (fils, ressources ; CH en dernier, arrêt pour publication par l'utilisateur) -- seulement si la mesure le désigne.
- [ ] Tir final par défaut rejoué deux fois ; retard du consommateur `hospital-registry` et outbox échantillonnés toutes les 15 s.
- [ ] `tests/load/rapport-final/` (`statistics.json`, `run.txt`, `synthese.md`), readme de l'epic, `deferred-work.md` (démarrage sous rafale, F13, F17, réserve de la story 10).

**Acceptance Criteria:**
- Given deux tirs par défaut, démo arrêtée, instance à 2 CPU et 1 Go, then chaque rapport de palier montre :
  - un p99 < 200 ms et moins de 1 % d'erreurs ;
  - aucune `degraded` et moins de 1 % de `not-requested` ;
  - 1 000 premières requêtes sans `degraded` ;
  - une instance ni tuée ni redémarrée.
  Sinon, la synthèse versionnée donne le débit le plus haut tenu, le goulot et les limites.
- Given la story terminée, then `tests/load/rapport-final/` contient le rapport, la configuration et la synthèse du dernier tir, et le readme de l'epic les reprend.
- Given `./mvnw verify`, les E2E et la CI, then tout est vert.

## Implementation Notes

## Plan Change Log

## Review Triage Log

## Design Notes

- Dans le client du JDK, les délais de connexion et de réponse se comptent à part, et le délai de lecture du corps de Spring en ajoute un troisième. Un appel lent sur un CPU saturé peut ainsi atteindre 2 à 3 fois 80 ms, ce qui maintient le disjoncteur en boucle d'ouverture. Sur le tir de référence, les appels `ok` ont une médiane de 38 ms : le délai de 80 ms est tenable si le client n'ajoute rien.
- Machine de mesure : 4 CPU partagés entre JMeter, l'instance, le registre, PostgreSQL, Kafka, Keycloak, OSRM et la supervision. Une machine plus puissante reste le recours si le CPU borne le tir (décision du 2027-01-01).
- Revue approfondie (`risk: high`).

## Verification

**Commands:**
- `./mvnw -B -pl services/recommendation-service verify` -- expected: vert, ArchUnit compris.
- `docker compose -p medhead stop` ; `tests/load/run.sh` deux fois, retard du groupe `hospital-registry` et outbox échantillonnés toutes les 15 s ; `docker compose -p medhead start` -- expected: critère tenu sur les deux rapports, ou synthèse honnête.
- `gh pr checks` -- expected: tous verts.
