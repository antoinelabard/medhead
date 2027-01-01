---
title: "Les tirs de charge ne dépendent pas du disque de la machine"
type: feature
ticket: '11'
created: '2027-01-01'
status: ready-for-dev
baseline_revision: ''
route: full
route_source: auto
risk: low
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

**Problem:** Sur la machine des mesures, les `fsync` du WAL de PostgreSQL (plus de 20 s) ralentissent le registre, Kafka et l'instance mesurée : les tirs de la story 10 sur disque finissent à 39–66 % d'erreurs. Le même code, PostgreSQL et Kafka en tmpfs, donne 0,04 % d'erreurs et un retard du consommateur revenu à zéro en moins de 30 s.

**Approach:** Un fichier Compose complémentaire sous `tests/load/` met PostgreSQL et Kafka en tmpfs ; `run.sh` l'ajoute par défaut au seul projet `medhead-load`, `--disk` le retire. `run.sh` vérifie la mémoire disponible avant de démarrer et consigne la condition et l'occupation des tmpfs dans `run.txt`.

**Décisions (2027-01-01) :**
- tmpfs : `postgres` `/var/lib/postgresql` 3 Go ; `kafka` `/var/lib/kafka/data` 2 Go, `uid=1000,gid=1000` (Kafka tourne en `appuser` et ne peut pas formater un tmpfs de root). Tailles issues du tir tmpfs (917 et 309 Mo occupés sur ~600 req/s servies) avec marge pour 800 req/s et un palier plus long.
- Mémoire requise au départ : tailles des tmpfs + 3 Go (marge des autres conteneurs, mesurée à 2,7 Go disponibles au plus bas) ; lue dans `MemAvailable`.
- Les volumes nommés restent déclarés dans `compose.yaml` ; le fichier complémentaire les retire des deux services par `!reset`.

## Boundaries & Constraints

**Always:**
- Le projet `medhead` (démo) n'est ni lu ni modifié par `run.sh` ; ses volumes restent sur disque.
- Une sortie en échec de `run.sh` supprime le projet comme avant (`down -v`), tmpfs compris.
- Aucun secret dans `run.txt`.

**Never:**
- toucher `compose.yaml` pour le profil `app`, le code des services, `recommendation.jmx` ;
- lancer un tir en tmpfs sans la mémoire requise.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Défaut | `run.sh` | PostgreSQL et Kafka en tmpfs ; `run.txt` : `stockage : tmpfs`, mémoire disponible, occupation en fin de tir | — |
| Disque | `run.sh --disk` | volumes nommés comme avant ; `run.txt` : `stockage : disque` | — |
| Mémoire insuffisante | `MemAvailable` < requis, sans `--disk` | rien ne démarre | message : requis, disponible, suggestion `--disk` |
| tmpfs plein | tir trop long | PostgreSQL ou Kafka en échec, tir non conforme | occupation consignée dans `run.txt` |
| `--keep` | tmpfs | projet gardé ; `down -v` ensuite libère la mémoire | — |

</frozen-after-approval>

## Code Map

- `compose.yaml` l.69-100 (`kafka`, volume `kafka-data`), l.310-326 (`postgres`, volume `postgres-data`) -- inchangé.
- `tests/load/compose.tmpfs.yaml` -- nouveau : `volumes: !reset []` et `tmpfs` pour les deux services.
- `tests/load/run.sh` -- usage l.2-16, options l.36-45, `compose()` l.80, `run.txt` l.148-159, fin et nettoyage l.98-105 (occupation des tmpfs à lire avant `down -v`).
- `readme.md` l.330-347 -- section des tirs de charge.
- Essai : fichier `COMPOSE_FILE` hors dépôt, tir `tests/load/results/20270101T185124Z` (plan de la story 10, Implementation Notes).

## Tasks & Acceptance

**Execution:**
- [ ] `tests/load/compose.tmpfs.yaml` -- tmpfs de PostgreSQL et de Kafka, tailles et propriétaire.
- [ ] `tests/load/run.sh` -- `--disk`, `-f compose.yaml -f tests/load/compose.tmpfs.yaml` par défaut, contrôle de mémoire avant tout démarrage, `stockage`, mémoire disponible et occupation des tmpfs dans `run.txt`.
- [ ] `readme.md` -- condition par défaut, `--disk`, mémoire requise, ce que le tmpfs ne mesure pas (durabilité, disque de la machine).
- [ ] Tir court `--disk` et tir par défaut, démo arrêtée puis relancée -- `run.txt` et chiffres dans Implementation Notes.

**Acceptance Criteria:**
- Given un tir par défaut, when il se termine, then `run.txt` indique `stockage : tmpfs`, la mémoire disponible au départ et l'occupation des deux tmpfs, et `docker inspect` montre PostgreSQL et Kafka de `medhead-load` sans volume nommé.
- Given `run.sh --disk --ramp-up 30 --hold 60 --rate 100`, then le tir tourne sur les volumes et `run.txt` indique `stockage : disque`.
- Given une mémoire requise supérieure à la mémoire disponible (seuil forcé pour le test), then `run.sh` s'arrête sans démarrer de conteneur.
- Given la démo avant et après, then ses volumes `medhead_postgres-data` et `medhead_kafka-data` sont inchangés.

## Implementation Notes

## Plan Change Log

## Review Triage Log

## Design Notes

- Le tmpfs écarte la latence du disque, pas la charge CPU : au tir tmpfs, l'instance mesurée restait à 99,5 % de `degraded` (CPU de la machine saturé par JMeter et ses milliers de fils). La story 9 traite JMeter.
- La story 9 modifie aussi `run.sh` (`run.txt`, synthèse) : son plan se lit sur le `run.sh` de cette story.

## Verification

**Commands:**
- `bash -n tests/load/run.sh` et `shellcheck tests/load/run.sh` s'il est présent -- expected: aucune erreur.
- `docker compose -p medhead stop` ; `tests/load/run.sh --disk --ramp-up 30 --hold 60 --rate 100` ; `tests/load/run.sh` ; `docker compose -p medhead start` -- expected: `run.txt` conforme dans chaque dossier de résultats, projet supprimé après chaque tir.
- `gh pr checks` -- expected: tous verts.
