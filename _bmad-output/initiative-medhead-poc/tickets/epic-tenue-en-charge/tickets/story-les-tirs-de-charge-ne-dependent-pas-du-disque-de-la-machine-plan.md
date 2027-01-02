---
title: "Les tirs de charge ne dépendent pas du disque de la machine"
type: feature
ticket: '11'
created: '2027-01-01'
status: built
baseline_revision: '875189d697ae1fc56fbc83377f32cf839b388976'
route: full
route_source: auto
risk: low
review: quick
review_source: pinned
lenses_ran: [quick]
review_loop_iteration: 0
followup_review_recommended: false
deferred: []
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
- [x] `tests/load/compose.tmpfs.yaml` -- tmpfs de PostgreSQL et de Kafka, tailles et propriétaire.
- [x] `tests/load/run.sh` -- `--disk`, `-f compose.yaml -f tests/load/compose.tmpfs.yaml` par défaut, contrôle de mémoire avant tout démarrage, `stockage`, mémoire disponible et occupation des tmpfs dans `run.txt`.
- [x] `readme.md` -- condition par défaut, `--disk`, mémoire requise, ce que le tmpfs ne mesure pas (durabilité, disque de la machine).
- [x] Tir court `--disk` et tir par défaut, démo arrêtée puis relancée -- `run.txt` et chiffres dans Implementation Notes.

**Acceptance Criteria:**
- Given un tir par défaut, when il se termine, then `run.txt` indique `stockage : tmpfs`, la mémoire disponible au départ et l'occupation des deux tmpfs, et `docker inspect` montre PostgreSQL et Kafka de `medhead-load` sans volume nommé.
- Given `run.sh --disk --ramp-up 30 --hold 60 --rate 100`, then le tir tourne sur les volumes et `run.txt` indique `stockage : disque`.
- Given une mémoire requise supérieure à la mémoire disponible (seuil forcé pour le test), then `run.sh` s'arrête sans démarrer de conteneur.
- Given la démo avant et après, then ses volumes `medhead_postgres-data` et `medhead_kafka-data` sont inchangés.

## Implementation Notes

**Fait (2027-01-01) :**
- `tests/load/compose.tmpfs.yaml` (nouveau) : `volumes: !reset []` et `tmpfs` pour `postgres` (`/var/lib/postgresql:size=3g`) et `kafka` (`/var/lib/kafka/data:size=2g,uid=1000,gid=1000`). `compose.yaml` inchangé.
- `tests/load/run.sh` : option `--disk` (usage mis à jour, `sed -n '2,19p'`) ; `compose()` passe `-f compose.yaml -f tests/load/compose.tmpfs.yaml` en mode tmpfs, et reste tel qu'avant (sans `-f`) avec `--disk`. Contrôle de `MemAvailable` après le `down -v` initial (qui libère les tmpfs d'un projet gardé par `--keep`) et avant toute construction ou démarrage : requis = somme des `size=…g` lues dans le fichier complémentaire (5 Gio) + 3 Gio = 8 Gio ; `MEDHEAD_LOAD_MEM_REQUIRED_GIB` (entier positif, en Gio) remplace ce seuil ; sinon arrêt avec requis, disponible et suggestion (`docker compose -p medhead stop` ou `--disk`). `run.txt` : `--disk` dans les arguments, ligne `stockage : tmpfs (…)` ou `stockage : disque (…)`, `mémoire disponible au départ`, et en tmpfs `occupation des tmpfs en fin de tir` (lue par `df -Pk` dans les deux conteneurs, dans `cleanup` avant le garde-fou des secrets et avant `down -v` : vaut pour la réussite, tout échec postérieur à l'écriture de `run.txt` et `--keep` ; « indisponible » si le conteneur ne répond pas).
- `readme.md` (section Tenue en charge) : condition par défaut, tailles, raison, ce que le tmpfs ne mesure pas (durabilité, tenue sur disque réel, et pas la charge CPU), mémoire requise et contrôle, `MEDHEAD_LOAD_MEM_REQUIRED_GIB`, `--disk`, tmpfs plein, `--keep` ; description de `run.txt` complétée.
- Écart mineur : les tailles du contrôle sont lues dans `compose.tmpfs.yaml` (une seule source) plutôt que recopiées dans `run.sh`.

**Vérification :**
- `bash -n tests/load/run.sh` : aucune erreur. `shellcheck` absent de la machine : non exécuté. `docker compose … -f compose.yaml -f tests/load/compose.tmpfs.yaml … config --quiet` : valide.
- Mémoire insuffisante (seuil forcé, démo démarrée) : `MEDHEAD_LOAD_MEM_REQUIRED_GIB=999 tests/load/run.sh` → « mémoire insuffisante … requis 999 Gio (MEDHEAD_LOAD_MEM_REQUIRED_GIB ; tmpfs 5 Gio), disponible 11.0 Gio … --disk. Aucun tir lancé. », code 1, aucune construction, 0 conteneur et 0 volume `medhead-load` avant et après, pas de dossier de résultats. `MEDHEAD_LOAD_MEM_REQUIRED_GIB=abc` → « attend un entier positif ».
- Démo arrêtée (`docker compose -p medhead stop`) pour les deux tirs, relancée ensuite (`start`, 8 conteneurs en marche). Disque libre : 17 puis 16 Go.
- Tir `--disk --ramp-up 30 --hold 60 --rate 100` → `tests/load/results/20270101T214814Z` : `run.txt` dit `stockage : disque (PostgreSQL et Kafka sur volumes nommés)`, mémoire disponible 13.5 Gio ; `docker inspect` pendant le tir : `postgres` monte `medhead-load_postgres-data`, `kafka` monte `medhead-load_kafka-data`, `HostConfig.Tmpfs` vide. Palier : 5 896 requêtes, 99,9 req/s, p95 21 ms, p99 32 ms, 0 % d'erreurs, 1 `degraded`, 0 `not-requested` (critère non tenu sur cette seule `degraded`, hors sujet ici). Projet supprimé ensuite (0 conteneur, 0 volume).
- Tir par défaut (`tests/load/run.sh`, 120 s + 300 s à 800 req/s) → `tests/load/results/20270101T215430Z` : `run.txt` dit `stockage : tmpfs (PostgreSQL et Kafka, tests/load/compose.tmpfs.yaml : 5 Gio, requis 8 Gio)`, mémoire disponible au départ 13.5 Gio, occupation en fin de tir : postgres 1 226 Mio sur 3 072 (40 %), kafka 444 Mio sur 2 048 (22 %). `docker inspect` pendant le tir : `postgres` sans aucun montage de volume, `Tmpfs` = `/var/lib/postgresql:size=3g` ; `kafka` sans volume nommé, `Tmpfs` = `/var/lib/kafka/data:size=2g,uid=1000,gid=1000` (restent les deux volumes anonymes déclarés par l'image `apache/kafka`, `/etc/kafka/secrets` et `/mnt/shared/config`, supprimés par le `down -v` : vérifié). `MemAvailable` le plus bas relevé pendant le tir (toutes les 10 s) : 5,5 Gio. Projet supprimé ensuite (0 conteneur, 0 volume).
- Chiffres du palier du tir par défaut : 239 227 requêtes, débit 785,0 req/s (visé 800), p95 5 233 ms, p99 6 106 ms, erreurs 20,58 %, 189 873 `degraded`, 65 181 `not-requested` (27,25 %) ; réponses nominales 49 332 (p95 6 047 ms, p99 6 134 ms). Critère NON tenu (p99, erreurs, degraded, not-requested). Les erreurs sont toutes côté client : 29 245 `ConnectTimeoutException` et 19 407 `SocketTimeoutException` (lecture) vers `recommendation-service-load`, 578 `Connection reset`. C'est nettement moins bon que le tir d'essai tmpfs (0,04 % d'erreurs, `tests/load/results/20270101T185124Z`) ; le disque n'est plus en cause (tmpfs confirmé), l'instance mesurée et la machine restent saturées en CPU (voir Design Notes) : hors critère de cette story, à traiter par les stories 9 et 6.
- Volumes de la démo, `docker volume inspect` avant et après (identiques) : `medhead_postgres-data` CreatedAt 2026-12-07T14:01:38+01:00, Mountpoint `/home/antoine/.local/share/docker/volumes/medhead_postgres-data/_data` ; `medhead_kafka-data` CreatedAt 2026-12-07T11:46:32+01:00, Mountpoint `/home/antoine/.local/share/docker/volumes/medhead_kafka-data/_data`.
- `gh pr checks` : non exécuté (ni commit ni push à cette étape).
- Après les correctifs de revue (`restart: "no"`, contrôle des unités de taille) : `bash -n` sans erreur ; seuil forcé toujours refusé ; `size=512m` substitué pour l'essai → « taille de tmpfs illisible … Aucun tir lancé. », fichier rétabli ; tir tmpfs `--ramp-up 30 --hold 60 --rate 100`, démo démarrée (`tests/load/results/20270101T221029Z`) : 100,2 req/s, p99 52 ms, 0 % d'erreurs, critère tenu ; `run.txt` : stockage tmpfs, occupation 96 Mio (postgres) et 16 Mio (kafka) ; projet supprimé (0 conteneur).

## Plan Change Log

## Review Triage Log

### 2027-01-01 — Review pass
- verdicts: 5 findings — high 0, medium 1, low 4, false 0, maybe-false 0
- findings:
  - `[medium]` `[patch]` `restart: unless-stopped` de `postgres` et `kafka` : plantés sur tmpfs plein, ils redémarrent sur un tmpfs vide (réinitialisation en plein tir) et l'occupation lue en fin de tir masque le remplissage — `restart: "no"` pour les deux services dans `compose.tmpfs.yaml` : le conteneur reste arrêté, `run.txt` dit « indisponible » ; tir court tmpfs vert.
  - `[low]` `[reject]` `MEDHEAD_LOAD_MEM_REQUIRED_GIB` démesuré (> 8,8·10¹² Gio) déborde l'arithmétique de bash et passe le contrôle — seuil absurde qu'on ne rencontre pas en usage ; le borner ajoute une garde sans usage courant.
  - `[low]` `[patch]` tailles hors `g` (`512m`) ignorées dans le calcul de la mémoire requise — `run.sh` lit les `size=` des seules lignes de montage et refuse toute taille qui n'est pas `size=<entier>g` ; vérifié avec `512m` (refus) et le fichier réel (accepté).
  - `[low]` `[patch]` l'indication de `--keep` omet le fichier complémentaire : piloter le projet gardé sans lui recréerait PostgreSQL et Kafka sur volumes — `run.sh` ajoute, en tmpfs, qu'il faut passer `-f compose.yaml -f tests/load/compose.tmpfs.yaml` à chaque commande.
  - `[low]` `[patch]` le readme conseille deux commandes différentes pour libérer la machine (`-p medhead stop` et `--profile app down`) — paragraphe aligné sur `docker compose -p medhead stop` puis `start`.

## Auto Run Result

- **Résumé** : tirs de charge avec PostgreSQL et Kafka de `medhead-load` en tmpfs par défaut (`tests/load/compose.tmpfs.yaml`, 3 + 2 Gio, `restart: "no"`), `--disk` pour les volumes ; contrôle de la mémoire disponible avant tout démarrage (tmpfs + 3 Gio, `MEDHEAD_LOAD_MEM_REQUIRED_GIB`) ; `run.txt` : stockage, mémoire disponible au départ, occupation des tmpfs en fin de tir.
- **Fichiers** : `tests/load/compose.tmpfs.yaml` (nouveau), `tests/load/run.sh` (`--disk`, contrôle de mémoire, `run.txt`, indication `--keep`), `readme.md` (section Tenue en charge).
- **Revue** : 4 correctifs (1 medium, 3 low), 0 report, 1 rejet (débordement d'un seuil absurde, low).
- **Revue de suivi recommandée** : non (aucun high, un seul medium corrigé) ; correctifs : high 0, medium 1, low 3.
- **Vérification** : `bash -n` ; mémoire insuffisante forcée (refus sans démarrage) ; tir court `--disk` (`20270101T214814Z`, volumes nommés) ; tir par défaut (`20270101T215430Z`, tmpfs, occupation 1 226 et 444 Mio) ; volumes de la démo inchangés ; après correctifs, tir court tmpfs (`20270101T221029Z`) vert. `shellcheck` absent.
- **Risques résiduels** : le tmpfs écarte le disque, pas le CPU : le tir par défaut reste non conforme (20,58 % d'erreurs, 79 % de `degraded`, délais de connexion côté JMeter) et varie fortement d'un tir à l'autre (0,04 % d'erreurs à l'essai) ; stories 9 et 6.

## Design Notes

- Le tmpfs écarte la latence du disque, pas la charge CPU : au tir tmpfs, l'instance mesurée restait à 99,5 % de `degraded` (CPU de la machine saturé par JMeter et ses milliers de fils). La story 9 traite JMeter.
- La story 9 modifie aussi `run.sh` (`run.txt`, synthèse) : son plan se lit sur le `run.sh` de cette story.

## Verification

**Commands:**
- `bash -n tests/load/run.sh` et `shellcheck tests/load/run.sh` s'il est présent -- expected: aucune erreur.
- `docker compose -p medhead stop` ; `tests/load/run.sh --disk --ramp-up 30 --hold 60 --rate 100` ; `tests/load/run.sh` ; `docker compose -p medhead start` -- expected: `run.txt` conforme dans chaque dossier de résultats, projet supprimé après chaque tir.
- `gh pr checks` -- expected: tous verts.
