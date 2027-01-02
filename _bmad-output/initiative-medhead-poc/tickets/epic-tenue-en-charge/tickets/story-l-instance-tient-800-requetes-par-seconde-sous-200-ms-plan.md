---
title: "L'instance tient 800 requêtes par seconde sous 200 ms"
type: feature
ticket: '6'
created: '2027-01-02'
status: built
baseline_revision: 'd6c2e263b3c1f471512b1f368cc676e9a3387a47'
route: full
route_source: auto
risk: high
review: thorough
review_source: pinned
lenses_ran: [blind-hunter, edge-case-hunter, verification-gap, intent-alignment]
review_loop_iteration: 1
followup_review_recommended: false
deferred: []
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
- [x] Client OSRM + tests -- délai unique de 80 ms, HTTP/1.1, connexions bornées ; tir consigné.
- [x] (non appliqué : pas mis en cause par la mesure) Disjoncteur + tests + note AD-8 -- seulement si la mesure le met en cause après le client ; F13 si réglage changé.
- [x] JVM -- mémoire du conteneur sous 1 Go avec marge ; tir consigné.
- [x] Producteur Kafka + tests -- `not-requested` sous 1 % dans les 50 ms, si la mesure le permet.
- [x] (non appliqué : pas désigné par la mesure) OSRM (fils, ressources ; CH en dernier, arrêt pour publication par l'utilisateur) -- seulement si la mesure le désigne.
- [x] Tir final par défaut rejoué deux fois ; retard du consommateur `hospital-registry` et outbox échantillonnés toutes les 15 s.
- [x] `tests/load/rapport-final/` (`statistics.json`, `run.txt`, `synthese.md`), readme de l'epic, `deferred-work.md` (démarrage sous rafale, F13, F17, réserve de la story 10).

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

**Conditions des tirs (2027-01-02).** Tous en tmpfs (story 11), pile de démonstration arrêtée pendant la série (relancée à la fin), 300 fils, instance `cpus 2, mem_limit 1.00 Gio`, 4 CPU / 15,5 Gio, ≥ 13 Gio de disque libre avant chaque tir. Chaque tir est suivi par `--keep` puis interrogation de Prometheus dans le réseau du projet (`increase[palier]` à la fin du palier), `docker stats` toutes les ~20 s, et dans le conteneur de l'instance `memory.current`/`memory.stat`/`memory.events`, `cpu.stat` et `cpu.pressure` (PSI), plus `/proc/pressure/cpu` de la machine ; puis `down -v`. Tirs courts : `--ramp-up 60 --hold 120` ; tirs par défaut : 120 s + 300 s à 800 req/s. Comparaison des tirs par défaut avec le tir de référence de la story 9 (`20270101T224540Z`, mêmes conditions).

| Tir | Dossier | p99 | `degraded` | `not-requested` | nominales | 1 000 premières (`degraded` / `not-req.`) | appels OSRM émis ≤ 80 ms | délai dépassé, moyenne | conteneur (anon max) |
|---|---|---|---|---|---|---|---|---|---|
| Réf. story 9 (défaut) | `20270101T224540Z` | 146 ms | 97,70 % | 2,03 % | 5 468 | 2 / 0 | 60,5 % | 165 ms | 953–992 Mio (`docker stats`) |
| s0 : `develop`, court | `20270102T080415Z` | 395 ms | 98,36 % | 1,78 % | 1 553 | 450 / 1 | 41,5 % | 153 ms | — |
| s1 : client OSRM, court | `20270102T081531Z` | 335 ms | 96,54 % | 21,06 % | 3 170 | 0 / 22 | 28,9 % | 190 ms | — |
| s1b : client OSRM, court (rejoué) | `20270102T082815Z` | 209 ms | 96,43 % | 11,24 % | 3 334 | 0 / 24 | 34,1 % | 141 ms | 983 Mio |
| d1 : client OSRM, défaut | `20270102T083630Z` | 155 ms | 95,25 % | 3,63 % | 10 885 | 0 / 0 | 59,8 % | 121 ms | 971 Mio |
| d2 : + tas à 50 %, défaut | `20270102T084907Z` | 190 ms | 94,49 % | 3,82 % | 12 999 | 0 / 16 | 63,3 % | 115 ms | 736 Mio |
| d3 : + `linger.ms` 5, défaut | `20270102T090142Z` | 203 ms | 93,35 % | 3,25 % | 15 826 | 0 / 0 | 67,1 % | 125 ms | 731 Mio |

Aucun tir n'a d'erreur HTTP (0,00 %) ; débit servi 799,8 à 815,6 req/s ; instance jamais tuée ni redémarrée.

**Levier 1 — client OSRM : gardé.**
- Changement : `OsrmTravelDistance` appelle directement le client HTTP du JDK (plus de `RestClient` ni `JdkClientHttpRequestFactory`), `HttpClient.Version.HTTP_1_1` explicite, `sendAsync` puis `get(reste du délai)` : une seule échéance de 80 ms pour l'appel entier (attente d'une place, connexion, en-têtes et corps) ; à l'échéance, l'échange est annulé (`cancel(true)`) et l'issue est `timeout`. Délai de connexion du client égal au délai OSRM (jamais atteint avant l'échéance). Connexions réutilisées (pool HTTP/1.1 du JDK) et bornées par un sémaphore de `MAX_CONCURRENT_CALLS` = 32 appels simultanés, rendu à la fin de l'échange (réponse, échec ou annulation) ; au-delà, l'appel attend dans la limite de son délai puis compte en `timeout`. Corps lu en octets et analysé par Jackson ; réponse ≥ 400 → `error` (« HTTP 400 », sans URL ni corps). `isTimeout` et sa règle de durée disparaissent : `timeout` = échéance atteinte ou `HttpTimeoutException` du JDK. Histogramme et étiquettes inchangés.
- Tests (`OsrmTravelDistanceTest`, +3) : appel lent abandonné avant 550 ms pour un délai de 300 ms (pas 600) ; cinq appels en HTTP/1.1, sans en-tête `Upgrade`, sur une seule connexion (port client unique) ; 40 appels simultanés contre un serveur lent : au plus 32 en cours côté serveur, au plus 32 connexions, les 8 en surplus attendent une place et réussissent. Tests existants inchangés et verts (dont corps coupé → `timeout`, 500 et `NoTable` → `error`).
- Mesure : au tir par défaut (d1 contre la référence), les délais dépassés se déclenchent à 121 ms en moyenne au lieu de 165 ms, les réponses nominales doublent (10 885 contre 5 468), `degraded` passe de 97,70 % à 95,25 %, les 1 000 premières requêtes n'ont plus de `degraded` (0 contre 2 ; 450 contre 0 en tir court) ; p99 comparable (155 contre 146 ms) ; `not-requested` plus haut (3,63 % contre 2,03 %, voir levier 4). Les deux tirs courts varient beaucoup entre eux (`not-requested` 21 % puis 11 %) : la décision est prise sur le tir par défaut. Le sémaphore n'est jamais saturé (~45 à 60 appels émis par seconde, disjoncteur ouvert le reste du temps). Gardé : il corrige le défaut visé (délais additionnés) et améliore le chemin OSRM mesuré.
- Constat qui oriente la suite : même avec une seule échéance, la moyenne d'un délai dépassé reste ~40 ms au-delà des 80 ms, et des appels `ok` (réponse complète avant l'échéance) sont enregistrés jusqu'à ~1 s : le fil virtuel qui attend la réponse reprend la main avec des dizaines de millisecondes de retard. Sonde directe d'OSRM pendant le palier de d3 (200 appels `table` 1 × 5 par `curl` dans le conteneur `routing-service`, mêmes points de Londres) : p50 3,8 ms, p95 8,4 ms, p99 12,4 ms, max 113 ms. OSRM répond donc bien sous 80 ms ; l'attente est côté instance. PSI de l'instance (`cpu.pressure`, « some » sur 10 s) : 46 à 51 % en moyenne au palier (ses tâches attendent un CPU la moitié du temps) alors que son quota de 2 CPU n'est presque jamais atteint (`nr_throttled` 54 périodes sur tout le tir d1, `process_cpu_usage` moyen 0,56 à 0,58 soit ~1,15 CPU) ; PSI de la machine 66 à 71 %, charge moyenne jusqu'à 16 pour 4 CPU, somme des conteneurs 300 à 390 % sur 400 %.

**Levier 2 — disjoncteur : non modifié (pas mis en cause).** Après le client, le disjoncteur s'ouvre encore 62 à 65 fois par tir par défaut et refuse 93 à 95 % des appels. Mais il réagit à des dépassements réels : 33 à 40 % des appels émis dépassent 80 ms (échéance atteinte, réponse non reçue), avec le retard d'ordonnancement de l'instance décrit ci-dessus ; `error` reste à 1 à 9 appels par palier (1 à 4 sur les tirs de leviers). Un seuil, une fenêtre ou une ouverture plus courte enverraient plus d'appels à OSRM sans les rendre plus rapides : un tiers au moins passeraient quand même au vol d'oiseau (`degraded`). Seuil, fenêtre, durée d'ouverture et comptage des dépassements inchangés, donc pas de note dans AD-8 ni de changement F13 (la décision du plan ne l'applique que si le réglage change).

**Levier 3 — mémoire de la JVM : gardé.**
- Changement : `services/recommendation-service/Dockerfile`, `JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=50"` (au lieu de 75) : tas maximal de 512 Mio sous la limite de 1 Gio, GC inchangé (Serial, choisi par la JVM sous 1 792 Mo). Vaut aussi pour l'instance de démonstration (sans limite : la moitié de la mémoire de la machine).
- Mesure (d2 contre d1) : mémoire anonyme du conteneur au plus 736 Mio au lieu de 971 Mio (marge ~290 Mio, aucune récupération forcée : `memory.events` `high`/`max`/`oom` à 0 dans les deux cas, pas de swap) ; tas utilisé au plus 377 Mo (432 Mo à 75 %) ; GC mineurs 467 au lieu de 375 sur le palier, 3,3 s de pause cumulée au lieu de 3,1 s ; nominales 12 999 contre 10 885, `degraded` 94,49 % contre 95,25 %, appels émis ≤ 80 ms 63,3 % contre 59,8 %. p99 190 contre 155 ms et `not-requested` 3,82 contre 3,63 % : dans l'écart observé d'un tir à l'autre (le p99 du palier ne dépend presque que des réponses `degraded`). Gardé : la marge mémoire visée par le plan est atteinte sans dégrader le chemin OSRM. Aucune variante de GC mesurée (le temps de pause cumulé, ~1 % du palier, ne borne pas le tir).

**Levier 4 — producteur Kafka : gardé.**
- Changement : `application.yml`, `linger.ms: 5` (au lieu de 0), `acks: all`, idempotence, `max.in.flight` 5 et `max.block.ms` aligné sur le délai de 50 ms inchangés (AD-5). Test : `ReservationProducerConfigurationTest` vérifie aussi `linger.ms` à 5 (resserré à la revue).
- Mesure (d3 contre d2) : `not-requested` 3,25 % contre 3,82 % (`medhead_reservation_publish_failures_total` +7 454 contre +9 283 sur le palier), `degraded` 93,35 % contre 94,49 %, nominales 15 826 contre 12 999, PSI de la machine 65,8 % contre 70,7 %, somme médiane des conteneurs 328 % contre 349 % ; p99 203 contre 190 ms (même remarque). Gardé. `not-requested` < 1 % non atteint : l'accusé arrive après 50 ms parce que le fil d'envoi du producteur et le broker attendent eux aussi un CPU (Kafka 75 à 86 % en moyenne au palier) ; un `linger.ms` plus long ajouterait son attente à chaque accusé sans lever cette cause (non essayé).

**Levier 5 — OSRM : non appliqué (pas désigné par la mesure) ; MLD garde.** Latence propre d'OSRM sous la charge du palier : p99 12,4 ms (sonde ci-dessus) ; CPU de `routing-service` 0 à 53 % ; ce n'est ni sa latence ni son CPU qui bornent le tir. Ni fils, ni ressources, ni CH : aucune modification sous `infra/osrm/`.

**Tirs finaux (défaut, rejoués deux fois).** Même code que d3, `--keep` pour Prometheus, retard du groupe `hospital-registry` (`kafka-consumer-groups.sh --describe` dans le conteneur Kafka) et lignes d'outbox non relayées (`psql` dans le conteneur PostgreSQL, sans mot de passe) relevés toutes les 15 s du début de JMeter à 5 min après sa fin.

| Palier | Tir final 1 `20270102T091536Z` | Tir final 2 `20270102T093137Z` (versionné) |
|---|---|---|
| Requêtes, débit, erreurs | 239 579, 802,2 req/s, 0 % | 239 181, 799,9 req/s, 0 % |
| p95 / p99 | 184 / 385 ms | 324 / 457 ms |
| `degraded` | 226 139 (94,39 %) | 227 910 (95,29 %) |
| `not-requested` | 14 804 (6,18 %) | 13 652 (5,71 %) |
| 1 000 premières (`degraded` / `not-req.`) | 0 / 18 | 0 / 1 |
| Appels OSRM émis ≤ 80 ms ; délai dépassé, moyenne | 56,6 % ; 134 ms | 48,3 % ; 152 ms |
| Ouvertures du disjoncteur (tir entier) | 65 | 64 |
| Retard `hospital-registry` max ; outbox non relayée max | 1 301 ; 600 | 1 194 ; 714 |
| Après la fin de JMeter | 0 et 0 dès le premier relevé, pendant 5 min | idem |
| Mémoire anonyme max ; instance | 727 Mio ; ni tuée ni redémarrée | 733 Mio ; idem |
| PSI instance / machine (moyenne) | 50 % / 71 % | 51 % / 73 % |
| Sonde OSRM `curl` au palier (p50 / p99) | 3,7 / 11,4 ms | 4,3 / 17,3 ms |

Les deux tirs finaux sont moins bons que d3 (même code) : chaque `kafka-consumer-groups.sh` lance une JVM de ~3,3 s de CPU (mesuré au tir 2 : 2,3 à 3,9 s par appel, 49 appels), soit ~0,2 CPU ajouté en continu sur une machine saturée. Verdict inchangé : **critère NON tenu** sur les deux rapports (p99, `degraded`, `not-requested`).

**Débit tenu (tirs courts, même code, sans relevé du retard).** 200 req/s `20270102T101035Z` : 201,0 req/s, p99 23 ms, 0 `degraded`, 0 `not-requested` — **tenu** ; 300 req/s `20270102T095736Z` : p99 33 ms, 1 `degraded` sur 35 768 (un `timeout`), 0 `not-requested` ; 400 req/s `20270102T094827Z` : p99 132 ms, 6 `degraded` sur 47 162, 0 `not-requested`, appels OSRM `ok` p50 3 ms, disjoncteur fermé au palier ; 600 req/s `20270102T100347Z` : p99 164 ms, 36 133 `degraded` (50,5 %), 0,40 % `not-requested`, 16 ouvertures. PSI de la machine : ~30 % (300), 46 % (400), 63 % (600), 66 à 73 % (800).

**Rapport et documents.** `tests/load/rapport-final/` : `statistics.json` et `run.txt` du tir final 2 (copiés de `tests/load/results/20270102T093137Z`, sans jeton), `synthese.md` (deux tirs finaux, début du tir, outbox et retard du registre, goulot, débit tenu, limites, pistes). `readme.md`, section « Tenue en charge » : état de l'epic, début du tir, sous-section « Résultat de la mesure (story 6) ». `deferred-work.md` : « rafale du début de tir » traitée pour la part `degraded` (nouvelle entrée ouverte « Début du tir » pour `not-requested`), F13 et F17 toujours ouverts avec les mesures du jour (nouvelles entrées), réserve de la story 10 levée en tmpfs (Traités) ; entrée disque de la story 10 inchangée.

**Vérification.**
- `./mvnw -B -pl services/recommendation-service verify` : BUILD SUCCESS, 144 tests, 0 échec (ArchUnit compris) après le client OSRM (premier essai : `WarmUpReadinessTest` en échec sur `bind: address already in use` de Testcontainers, défaut connu de la machine, vert au second) et de nouveau après le tas et `linger.ms`.
- E2E non joués en local : profil `app` inchangé (l'image change seulement par `JAVA_TOOL_OPTIONS`), la CI les joue.
- Pile de démonstration : arrêtée pendant toute la série, relancée à la fin (`docker compose -p medhead start`, conteneurs sains) ; projet `medhead-load` supprimé (`down -v`) après chaque tir.
- Incident machine : le greffon `docker-buildx` a échoué (« function symbol table not sorted by PC offset ») sur un bit inversé dans sa copie en cache mémoire (`dpkg -V` : somme différente ; fichier intact après éviction du cache par `posix_fadvise(DONTNEED)`, sans droits root) ; un tir court relancé, aucun autre effet.

**Critères d'acceptation.**
- AC1 (deux tirs par défaut) : **non tenu** — p99 385 et 457 ms, 94,39 et 95,29 % de `degraded`, 6,18 et 5,71 % de `not-requested` ; tenus : erreurs 0 %, 1 000 premières requêtes sans `degraded` (deux tirs), instance ni tuée ni redémarrée. La synthèse versionnée donne le débit le plus haut tenu (200 req/s), le goulot (CPU de la machine) et les limites.
- AC2 (rapport versionné) : tenu — `tests/load/rapport-final/` (`statistics.json`, `run.txt`, `synthese.md`) et readme de l'epic.
- AC3 : `verify` vert ; E2E et CI à constater sur la PR (`gh pr checks`).
- Story terminée sans déclarer l'epic fini : la suite (machine plus puissante, JMeter et supervision à part, CPU réservés à l'instance) revient à l'utilisateur.

## Plan Change Log

- 2027-01-02 — Borne des connexions OSRM : constante `MAX_CONCURRENT_CALLS` (32) dans l'adaptateur plutôt qu'un réglage de `RoutingProperties` (pas de nouvelle variable d'environnement ni de changement de `compose.yaml`) ; jamais atteinte aux tirs (~45 à 60 appels émis par seconde).
- 2027-01-02 — Issue `timeout` : la règle de durée de la story 9 (`isTimeout`) disparaît avec `RestClient` ; `timeout` = échéance unique atteinte ou `HttpTimeoutException`, `error` = réponse ≥ 400 ou autre échec. Séries, étiquettes et seuil de l'histogramme inchangés (AD-15) ; même sens qu'avant.
- 2027-01-02 — Tirs : pile de démonstration arrêtée une fois pour toute la série (et non autour de chaque tir), relancée à la fin. Tirs courts jugés trop variables pour décider (deux tirs identiques : 21 % puis 11 % de `not-requested`) : chaque levier est décidé sur un tir par défaut.
- 2027-01-02 — Mesures ajoutées au dispositif des tirs (hors dépôt, script local) : PSI et `cpu.stat` du cgroup de l'instance, PSI de la machine, sonde `curl` d'OSRM dans son conteneur ; elles établissent le goulot. Tirs courts à 200, 300, 400 et 600 req/s pour le débit tenu (critère 5 de la story).
- 2027-01-02 — Hors Code Map : `ReservationProducerConfigurationTest` (vérifie `linger.ms`) ; `deferred-work.md` suit la convention du fichier (entrées d'origine inchangées, nouvelles entrées ouvertes, résolutions sous « Traités »).

## Review Triage Log

### 2027-01-02 — Review pass
- verdicts: 37 findings — high 0, medium 7, low 28, false 1, maybe-false 1
- lenses: blind-hunter (1–18), edge-case-hunter (19–24), verification-gap (25–28), intent-alignment (29–37)
- findings:
  - `[low]` `[patch]` Le sémaphore ne borne pas les connexions à l'échéance (place rendue à l'annulation, socket encore en fermeture) — Javadoc de `MAX_CONCURRENT_CALLS` : borne des appels en cours, dépassement bref possible des connexions.
  - `[low]` `[patch]` Chaque délai dépassé ferme une connexion, « connexions réutilisées » trop absolu — Javadoc de classe : un appel annulé ferme la sienne.
  - `[medium]` `[patch]` Aucun test ne vérifie que les places reviennent après des annulations — `slotsComeBackAfterMoreTimeoutsThanSlots` : 33 délais dépassés par le préchauffage, puis appel `ok`.
  - `[medium]` `[patch]` `aSlowCallIsAbandonedAtTheTimeoutNotAtTwiceIt` ne distingue pas l'ancien client (en-têtes et corps retardés ensemble) — réécrit : en-têtes à 250 ms, corps après le délai, durée < 450 ms pour 300 ms.
  - `[low]` `[patch]` Le test de concurrence ne prouve ni la borne atteinte ni l'attente du surplus ; variable `calls` qui masque l'assistant — `maxInFlight == 32`, durée ≥ 2 vagues, variable renommée.
  - `[low]` `[defer]` L'attente d'une place est comptée `timeout` et compte pour le disjoncteur — jamais saturée aux tirs (~45–60 appels/s) ; entrée dans `deferred-work.md`.
  - `[low]` `[patch]` Requête émise sans temps restant si la place arrive à l'échéance — place rendue et `timeout` sans émission.
  - `[low]` `[patch]` `HttpClient` jamais fermé — l'adaptateur est `AutoCloseable`, `shutdownNow()` à l'arrêt du contexte.
  - `[low]` `[patch]` Test `linger.ms` entre 0 et 5 passe aussi à 0 ; Javadoc contradictoire — assertion à 5, Javadoc renvoyée à `application.yml`.
  - `[low]` `[patch]` Leviers 3 et 4 gardés sur un tir chacun, gains dans le bruit — `synthese.md` : gardés sur leur effet ciblé mesuré et plausible, pas sur un gain démontré.
  - `[low]` `[patch]` Plage « même code » 190–457 ms fausse (190 ms = d2, sans `linger.ms` 5) — 203–457 ms (d3 et tirs finaux).
  - `[low]` `[patch]` `error` 1–9 contre 1–4 et `process_cpu_usage` 0,54 contre 0,56 selon le document — périmètres précisés (tirs finaux contre tirs de leviers).
  - `[low]` `[patch]` Un seul des deux tirs finaux versionné — `statistics-tir1.json` et `run-tir1.txt` ajoutés à `rapport-final/`.
  - `[low]` `[defer]` Scripts de relevé (retard, outbox, PSI, sonde OSRM) hors dépôt — entrée dans `deferred-work.md`, à verser sous `tests/load/`.
  - `[low]` `[patch]` Rapport issu de code non commité — `synthese.md` : changements de cette PR, hors tests et ajustements de revue sans effet sur le chemin mesuré.
  - `[false]` `[reject]` Frontmatter `lenses_ran` sans triage — relevé pendant la revue en cours ; journal écrit ici.
  - `[low]` `[patch]` Tâches non appliquées cochées — marquées « non appliqué : pas mis en cause / désigné par la mesure ».
  - `[low]` `[patch]` Tas à 50 % aussi pour l'instance de démonstration, sans note — commentaire du `Dockerfile`.
  - `[low]` `[reject]` Construction de la requête hors du `try` (`IllegalArgumentException` possible) — URL validée à la configuration, coordonnées formatées en chiffres ; pas de cas réel.
  - `[low]` `[reject]` URL OSRM avec chaîne de requête mal concaténée — URL interne fixe (`http://routing-service:5000`), sans requête ni fragment.
  - `[low]` `[patch]` Borne du sémaphore souple à l'échéance (doublon du 1er constat) — même correctif de Javadoc.
  - `[maybe-false]` `[reject]` Ports clients > 32 possibles, test instable — le client ne complète la réponse qu'après lecture du corps et remise au pool ; verify vert trois fois.
  - `[medium]` `[patch]` Test de délai unique non discriminant (doublon) — même réécriture.
  - `[low]` `[defer]` Attente d'une place comptée `timeout` (doublon) — même entrée reportée.
  - `[medium]` `[patch]` Délai unique : en-têtes tôt, corps tard jamais testé — même réécriture ; le test du corps tardif borne aussi la durée.
  - `[medium]` `[patch]` Fuite de place sur annulation invisible (doublon) — même test ajouté.
  - `[low]` `[patch]` Corps 200 non JSON jamais testé — `aNonJsonBodyIsAnErrorNotAnEscapedException` : `error`, aucune coordonnée journalisée.
  - `[low]` `[patch]` Nom et commentaire périmés de `aBodyCutByTheReadTimeoutIsTimedAsTimeout` — renommé `aBodyArrivingAfterTheDeadlineIsTimedAsTimeout`, durée < 450 ms.
  - `[medium]` `[intent_gap]` Sous charge, les délais se déclenchent à 115–152 ms et non ~80 ms (ligne « OSRM lent » de la matrice) — code à échéance unique prouvé par les tests ; l'écart vient du CPU de la machine, il fait partie du critère non tenu remis à l'utilisateur.
  - `[medium]` `[patch]` Test de délai unique non discriminant (doublon intent) — même réécriture.
  - `[low]` `[defer]` Borne de 32 non mesurée — jamais atteinte ; liée à l'entrée reportée sur l'attente d'une place.
  - `[low]` `[patch]` Test `linger.ms` qui n'épingle pas le changement (doublon) — assertion à 5.
  - `[low]` `[patch]` Décisions de leviers sur un tir, dans le bruit (doublon) — même reformulation.
  - `[low]` `[patch]` Changement JVM dans l'image, qui touche aussi la démo — documenté (plan, `Dockerfile`) ; profil `app` de `compose.yaml` inchangé.
  - `[low]` `[defer]` `timeout` couvre désormais l'attente d'une place (AD-15) — même entrée reportée.
  - `[low]` `[defer]` Levier 5 écarté sur une sonde hors dépôt — même entrée reportée (scripts à verser).
  - `[low]` `[reject]` Relevé du retard (~0,2 CPU) pendant les tirs finaux, 200 req/s sur un seul tir court — documentés dans `synthese.md` ; verdict inchangé sans relevé (d3).

## Auto Run Result

- **Résumé** : leviers parcourus dans l'ordre du plan. Gardés : client OSRM du JDK à échéance unique de 80 ms (attente d'une place, connexion, en-têtes, corps), HTTP/1.1, 32 appels en cours au plus, annulation à l'échéance ; tas à 50 % (`MaxRAMPercentage`) ; `linger.ms` 5. Non appliqués, faute d'être désignés par la mesure : disjoncteur, OSRM (fils, ressources, CH). **Critère non tenu** sur cette machine : deux tirs finaux par défaut à 800 req/s, 0 % d'erreurs, instance jamais tuée, 0 `degraded` dans les 1 000 premières requêtes, mais p99 385 / 457 ms, `degraded` 94–95 %, `not-requested` 5,7–6,2 %. Goulot : CPU de la machine (conteneurs à 3,3–3,6 CPU sur 4, l'instance n'obtient que ~1,1 de ses 2 CPU) ; OSRM répond en p99 11–17 ms. Plus haut débit tenu : 200 req/s (tir court). Réserve de la story 10 levée en tmpfs (retard ≤ 1 301, 0 dès la fin).
- **Fichiers** : `OsrmTravelDistance.java`, `OsrmTravelDistanceTest.java`, `ReservationProducerConfigurationTest.java`, `application.yml`, `Dockerfile` de `recommendation-service`, `tests/load/rapport-final/` (`statistics.json`, `run.txt`, `statistics-tir1.json`, `run-tir1.txt`, `synthese.md`), `readme.md`, `deferred-work.md`, ce plan.
- **Revue** (approfondie, 4 lentilles) : 25 correctifs (dont 7 medium, tous sur les tests du client et la libération des places), 6 reports (2 entrées de `deferred-work.md` : scripts de relevé à verser, attente d'une place comptée `timeout`), 5 rejets, 1 `intent_gap` (délais à 115–152 ms sous charge au lieu de ~80 ms : cause CPU, partie du critère non tenu).
- **Revue de suivi recommandée** : non (aucun high ; les medium sont des tests ajoutés ou resserrés, verts) ; correctifs : high 0, medium 7, low 18.
- **Vérification** : `./mvnw -B -pl services/recommendation-service verify` vert avant la revue (144 tests) et après les correctifs (146 tests, ArchUnit compris) ; tirs consignés dans Implementation Notes et `tests/load/rapport-final/synthese.md`. E2E et CI à constater sur la PR.
- **Risques résiduels** : critère de l'epic non tenu sur une machine à 4 CPU partagés — la suite (machine plus puissante, JMeter et observabilité sur une autre machine, ou critère renégocié) revient à l'utilisateur ; correctifs de revue non remesurés en tir (ils ne touchent que les tests, la Javadoc, l'arrêt du client et l'émission sans temps restant, hors chemin nominal) ; tirs de leviers uniques, dans un écart d'un tir à l'autre plus large que certains gains.

## Design Notes

- Dans le client du JDK, les délais de connexion et de réponse se comptent à part, et le délai de lecture du corps de Spring en ajoute un troisième. Un appel lent sur un CPU saturé peut ainsi atteindre 2 à 3 fois 80 ms, ce qui maintient le disjoncteur en boucle d'ouverture. Sur le tir de référence, les appels `ok` ont une médiane de 38 ms : le délai de 80 ms est tenable si le client n'ajoute rien.
- Machine de mesure : 4 CPU partagés entre JMeter, l'instance, le registre, PostgreSQL, Kafka, Keycloak, OSRM et la supervision. Une machine plus puissante reste le recours si le CPU borne le tir (décision du 2027-01-01).
- Revue approfondie (`risk: high`).

## Verification

**Commands:**
- `./mvnw -B -pl services/recommendation-service verify` -- expected: vert, ArchUnit compris.
- `docker compose -p medhead stop` ; `tests/load/run.sh` deux fois, retard du groupe `hospital-registry` et outbox échantillonnés toutes les 15 s ; `docker compose -p medhead start` -- expected: critère tenu sur les deux rapports, ou synthèse honnête.
- `gh pr checks` -- expected: tous verts.
