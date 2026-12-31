---
title: "L'instance tient 800 requêtes par seconde sous 200 ms"
type: feature
ticket: '6'
created: '2026-12-31'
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
  - '{project-root}/_bmad-output/initiative-medhead-poc/tickets/epic-tenue-en-charge/tickets/story-l-instance-tient-800-requetes-par-seconde-sous-200-ms.md'
  - '{project-root}/_bmad-output/initiative-medhead-plateforme/architecture-medhead-plateforme/architecture-medhead-plateforme.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Au tir de référence (`20261230T212802Z`), 98 % des réponses du palier sont `degraded` : OSRM ne répond plus dans les 80 ms dès 100 à 300 req/s et le disjoncteur s'ouvre par cycles ; 2 à 14 % de `not-requested` ; aucune métrique serveur ne montre ni la latence d'OSRM ni la part `degraded` ; JMeter ouvre une connexion par arrivée ; le début du tir n'est pas compté à part.

**Approach:** Rendre le chemin OSRM observable, puis appliquer les leviers dans l'ordre du ticket en mesurant après chacun (tir consigné dans le plan) : client HTTP vers OSRM, fils et ressources d'OSRM, réglages du disjoncteur si la mesure les met en cause, CH seulement si OSRM reste le goulot, producteur Kafka, mémoire de la JVM. JMeter passe à des connexions réutilisées ; `run.sh` compte le début du tir ; le rapport final et sa synthèse sont versionnés, critère tenu ou non.

**Décisions (2026-12-30, raffinement ; 2026-12-31, plan) :**
- Cinq candidats, délai OSRM de 80 ms, délai d'accusé de 50 ms et `max.block.ms` aligné : inchangés. Réglages du disjoncteur modifiables seulement sur mesure, avec une note datée dans AD-8.
- Métriques ajoutées préfixées `medhead_`, étiquette `service`, port 8081 seul : latence des appels à OSRM (histogramme, seuil à 80 ms), réponses de recommandation par `degraded` et `reservation`.
- JMeter : fils en nombre fixe qui bouclent avec connexions réutilisées, cadence réglée par un minuteur de débit à arrivées aléatoires (montée puis palier) ; la cadence démarre après la demande du jeton. Le readme dit la différence avec le modèle ouvert.
- Fils d'OSRM et ressources de `routing-service` : réglés dans `compose.yaml` (surcharge de l'`entrypoint`), jamais dans `infra/osrm/`.
- CH : le workflow « Données OSRM » publie dès qu'une branche poussée touche `infra/osrm/`. L'agent prépare le changement (CH, nouvelle étiquette distincte, note datée dans AD-8) sans le pousser, s'arrête et le remet à l'utilisateur, qui publie ; la story reprend avec l'image publiée.
- Tirs qui comptent : démo arrêtée par l'utilisateur ; l'agent ne touche jamais au projet `medhead`. Tir final joué deux fois.

## Boundaries & Constraints

**Always:**
- AD-8 (cinq candidats, 80 ms, présence du disjoncteur, repli à vol d'oiseau), AD-5 (50 ms), AD-15 (aucune coordonnée dans les journaux ni les étiquettes de métriques), AD-16 (instance 2 CPU / 1 Go, `tests/load/run.sh`, projet `medhead-load`).
- Préchauffage et readiness de la story 3, client `medhead-load-test` réservé à `load` (story 5), relais de la story 8 : inchangés.
- Profil `app` seul : aucun port publié en plus, E2E inchangés.
- Chaque levier : un tir mesuré avant et après, consigné dans Implementation Notes ; un levier sans gain mesuré est retiré.

**Never:**
- cache de distances, moins de candidats, délai relevé pour masquer la charge ;
- pousser une modification de `infra/osrm/` ou lancer le workflow « Données OSRM » ;
- versionner `tests/load/results/` en entier (seuls les fichiers du rapport final retenus vont sous `tests/load/reports/`).

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Palier tenu | tir par défaut, démo arrêtée | p99 < 200 ms, < 1 % d'erreurs, 0 `degraded`, < 1 % `not-requested`, instance ni tuée ni redémarrée | — |
| Début du tir | 1 000 premières requêtes, montée comprise | 0 `degraded`, < 1 % `not-requested`, comptés à part par `run.sh` | — |
| OSRM lent | appel au-delà de 80 ms | histogramme et part `degraded` visibles dans Grafana ; repli à vol d'oiseau | disjoncteur inchangé dans son principe |
| CH nécessaire | OSRM reste le goulot après client et fils | changement préparé, non poussé ; arrêt pour l'utilisateur | reprise après publication |
| Critère hors d'atteinte | leviers épuisés | synthèse : débit le plus haut tenu, goulot, limites de la machine | story terminée sans clore l'epic |

</frozen-after-approval>

## Code Map

- `services/recommendation-service/.../adapters/out/routing/OsrmTravelDistance.java` -- l.42-45 `HttpClient` sans version (HTTP/2 + h2c par défaut), délai de lecture 80 ms par `JdkClientHttpRequestFactory` ; l.46-55 Resilience4j `CircuitBreaker.of("osrm")` (COUNT_BASED, fenêtre 10, min 5, seuil 50 %, ouverture 5 s, 2 appels en demi-ouverture, tout échec compte) ; l.90-113 appel `/table/v1/driving` ; aucune métrique.
- `.../routing/RoutingProperties.java` -- délai, candidats, détour, durée d'ouverture.
- `.../application/RecommendHospital.java` l.91-102 -- repli `byCrowFlight`, `degraded=true` : point de comptage des réponses.
- `.../adapters/out/kafka/ReservationProducerConfiguration.java`, `KafkaBedReservationPublisher.java` l.240-259 -- délai unique de 50 ms ; `application.yml` l.63-72 (`acks: all`, idempotence, `linger.ms: 0`).
- `services/recommendation-service/Dockerfile` l.47-48 -- `-XX:MaxRAMPercentage=75`, aucun réglage de GC.
- `infra/osrm/Dockerfile` -- MLD (`osrm-partition`, `osrm-customize`), `--algorithm mld`, sans `--threads` ; `ARG OSRM_DATA_TAG` ; `.github/workflows/osrm-data.yml` publie sur `push` touchant `infra/osrm/**`.
- Étiquette OSRM : `compose.yaml` l.298, `src/test/.../support/Containers.java` l.14.
- `tests/load/recommendation.jmx` -- `OpenModelThreadGroup` l.91-96 (un fil par arrivée), échantillonneur HttpClient4 `use_keepalive=true` l.125-147, post-traitement des libellés l.149-170.
- `tests/load/run.sh` -- `run.txt` l.148-159 (sans limites de l'instance), fenêtre du palier l.225-226, rapport l.227-239, synthèse l.246-283.
- `compose.yaml` -- `recommendation-service-load` l.154-160, `jmeter` (sysctls d'une connexion par arrivée l.192-196), `routing-service`.
- `infra/grafana/dashboards/tenue-en-charge.json` -- 4 panneaux ; nouveaux panneaux à y=18.

## Tasks & Acceptance

**Execution:**
- [ ] `RecommendHospital.java`, `OsrmTravelDistance.java` + test -- compteur des réponses (`degraded`, `reservation`) et histogramme des appels OSRM (seuil 80 ms), sur 8081.
- [ ] `tenue-en-charge.json` -- panneaux latence OSRM p95/p99 face à 80 ms et part `degraded`.
- [ ] `recommendation.jmx`, `run.sh`, `compose.yaml` (`jmeter`) -- fils fixes et connexions réutilisées ; comptes des 1 000 premières requêtes ; limites de l'instance dans `run.txt`.
- [ ] Tir de référence avec le nouveau plan JMeter, consigné.
- [ ] `OsrmTravelDistance.java` -- client HTTP/1.1 à connexions réutilisées, délai par requête ; tir consigné.
- [ ] `compose.yaml` (`routing-service`) -- `--threads` et ressources ; tir consigné.
- [ ] Disjoncteur, Kafka, JVM -- seulement si la mesure les désigne ; note datée dans AD-8 pour un réglage du disjoncteur ; tir consigné par levier.
- [ ] CH si nécessaire -- préparé sans pousser, arrêt (`blocked`, « publication OSRM requise »).
- [ ] `tests/load/reports/<date>/` -- statistiques par libellé, `run.txt`, synthèse (critères, début du tir, arriéré de l'outbox, CPU du relais, limites de la machine) ; tir final joué deux fois.
- [ ] `readme.md` -- chiffres, limites, modèle de charge ; `deferred-work.md` -- entrées « démarrage sous rafale », F17, F13 : résolution avec la mesure (L2).

**Acceptance Criteria:**
- Given la story 6 du ticket, then chacun de ses critères 1 à 7 est démontré par le rapport versionné, Grafana ou un test.
- Given `./mvnw verify` et la CI, then tout est vert, profil `app` inchangé.

## Implementation Notes

## Plan Change Log

## Review Triage Log

## Design Notes

- Le modèle ouvert de JMeter crée un fil par arrivée : aucune connexion réutilisable. Un groupe de fils fixes avec un *Precise Throughput Timer* garde des arrivées aléatoires à cadence imposée ; le nombre de fils doit dépasser débit × latence au pire (par exemple 200 à 300) pour que la cadence ne dépende pas des réponses.
- Le JDK tente `h2c` sur `http://` ; forcer HTTP/1.1 évite la négociation, et un délai par requête plutôt qu'à la fabrique évite de fermer une connexion saine à chaque dépassement.
- Ordre de lecture d'un tir : part `degraded` dans le temps, p99 OSRM face à 80 ms, CPU de `routing-service` et de l'instance (Grafana / `docker stats`).

## Verification

**Commands:**
- `./mvnw -B -pl services/recommendation-service verify` -- expected: vert.
- Tir par défaut `tests/load/run.sh` (démo arrêtée), après chaque levier -- expected: chiffres consignés ; au final, critères 2 et 6 tenus, ou synthèse de borne.
- `git status` -- expected: aucun fichier de `infra/osrm/` dans un commit poussé sans l'accord de l'utilisateur.
- `gh pr checks` -- expected: tous verts.

**Manual checks:**
- Grafana pendant le tir final : latence OSRM, part `degraded`, p95/p99, débit et erreurs face aux seuils.
