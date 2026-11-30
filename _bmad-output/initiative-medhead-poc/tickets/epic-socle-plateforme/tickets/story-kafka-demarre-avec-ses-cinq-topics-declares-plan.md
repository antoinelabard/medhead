---
title: 'Kafka démarre avec ses cinq topics déclarés'
type: feature
ticket: '4'
created: '2026-11-30'
status: built
baseline_revision: '63c05f9eb1a3e486ae009f5041eed4b1d6c2ca54'
route: full
route_source: auto
risk: low
review: quick
review_source: pinned
lenses_ran: [quick]
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/initiative-medhead-plateforme/architecture-medhead-plateforme/architecture-medhead-plateforme.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Le bus d'événements de l'architecture (AD-3, AD-4) n'existe pas : ni broker, ni déclaration des topics, alors que l'epic recommandation va produire et consommer sur ces cinq topics.

**Approach:** Kafka 4.4.0 en KRaft un nœud dans Compose (profil `app`, réseau `backend`, aucun port publié, auto-création désactivée), `infra/kafka/topics.yaml` comme unique déclaration des cinq topics, et un service ponctuel `kafka-init` qui les crée ou les aligne sur ce fichier, vérifie le résultat, et doit réussir avant que les services démarrent.

## Boundaries & Constraints

**Always:** image `apache/kafka:4.4.0` ; `auto.create.topics.enable=false` ; topics d'état `medhead.hospitals.hospital-profile-changed.v1` et `medhead.beds.hospital-capacity-changed.v1` compactés, 6 partitions ; topics de réservation `medhead.beds.bed-reservation-{requested,confirmed,rejected}.v1` en suppression, rétention 7 jours, 6 partitions ; facteur de réplication déclaré dans `topics.yaml` (1 en PoC) ; `kafka-init` idempotent : crée les topics absents, réaligne `cleanup.policy` et `retention.ms`, échoue si un topic existant a un autre nombre de partitions (AD-3 : il ne change jamais), puis vérifie chaque topic contre le fichier ; `recommendation-service` et `hospital-registry` attendent `kafka-init` (`service_completed_successfully`) ; données Kafka dans un volume nommé ; versions exactes épinglées ; conteneurs non root.

**Never:** port Kafka publié sur l'hôte (la surcharge de développement viendra quand un besoin apparaîtra) ; topic créé par un service ou par auto-création ; producteur ou consommateur dans les services (epic recommandation) ; JSON Schema des événements (`contracts/events/`, epic recommandation) ; changement du nombre de partitions d'un topic existant ; Kafka trois nœuds (socle).

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Premier démarrage | `docker compose --profile app up -d --build --wait` sur volumes vides | 5 topics créés conformes à `topics.yaml`, `kafka-init` terminé en 0, tous les services healthy | No error expected |
| Redémarrage | même commande, topics déjà présents | `kafka-init` réussit sans recréer ni modifier | No error expected |
| Configuration modifiée | `retention.ms` changé dans `topics.yaml` | `kafka-init` réaligne la configuration du topic | No error expected |
| Partitions modifiées | nombre de partitions changé dans `topics.yaml` pour un topic existant | `kafka-init` échoue avec un message nommant le topic ; les services ne démarrent pas | sortie non nulle |
| Auto-création | production vers un topic non déclaré | refusée (topic inexistant) | `auto.create.topics.enable=false` |
| Isolation | depuis l'hôte, `localhost:9092` | connexion refusée | aucun port publié |

</frozen-after-approval>

## Code Map

- `compose.yaml` -- ajouter `kafka`, `kafka-init`, volume `kafka-data` ; `depends_on` de `recommendation-service` et `hospital-registry` ; réseau `backend` interne (sans sortie) déjà en place.
- `apache/kafka:4.4.0` -- utilisateur `appuser` (1000), `bash`, outils `/opt/kafka/bin/kafka-{topics,configs,broker-api-versions}.sh` ; ni `python3` ni `jq` ni parseur YAML.
- `mikefarah/yq:4.54.3` -- binaire statique `/usr/bin/yq` à copier dans l'image `kafka-init`.
- Architecture AD-3 (topics, `kafka-init`, `auto.create.topics.enable=false`), AD-4 (table des 5 topics, clé `hospitalId`).
- `readme.md` -- section « Démarrer la PoC ».

## Tasks & Acceptance

**Execution:**
- [x] `infra/kafka/topics.yaml` -- les 5 topics : nom, partitions, facteur de réplication, `cleanup.policy`, `retention.ms` pour les topics de réservation -- déclaration unique.
- [x] `infra/kafka/init-topics.sh` -- lit `topics.yaml` avec `yq` ; crée, réaligne, échoue sur partitions divergentes, vérifie ; journalise chaque action -- création des topics.
- [x] `infra/kafka/Dockerfile` -- `apache/kafka:4.4.0` + `yq` copié depuis `mikefarah/yq:4.54.3`, script et `topics.yaml` embarqués, utilisateur non root -- image `kafka-init`.
- [x] `compose.yaml` -- service `kafka` (KRaft un nœud, broker + contrôleur, `auto.create.topics.enable=false`, réplication interne à 1, healthcheck `kafka-broker-api-versions.sh`, volume), service `kafka-init` (build `infra/kafka`, après `kafka` healthy), dépendances des deux services Java -- démarrage.
- [x] `readme.md` -- Kafka et `kafka-init` dans « Démarrer la PoC » -- documentation.

**Acceptance Criteria:**
- Given la PoC démarrée, when on décrit les topics depuis le conteneur `kafka`, then leurs noms, partitions et configurations correspondent exactement à `topics.yaml`.

## Implementation Notes

- `topics.yaml` : liste `topics` avec `name`, `partitions`, `replicationFactor` et une table `config` générique (`cleanup.policy`, `retention.ms`) ; `init-topics.sh` applique toute clé de `config` sans la connaître à l'avance.
- `kafka-init` : image `infra/kafka/Dockerfile` (`apache/kafka:4.4.0` + `yq` statique copié de `mikefarah/yq:4.54.3`, utilisateur `appuser`), `topics.yaml` embarqué dans `/etc/medhead/` ; chemin et bootstrap surchargeables (`MEDHEAD_KAFKA_TOPICS_FILE`, `MEDHEAD_KAFKA_BOOTSTRAP_SERVERS`).
- Kafka : `CLUSTER_ID` fixe (requis par le format KRaft du volume), réplication des topics internes à 1 (offsets, transactions, share coordinator), `KAFKA_LOG_DIRS=/var/lib/kafka/data` (répertoire de l'image appartenant à `appuser`) sur le volume `kafka-data`.
- Après revue : `init-topics.sh` compare la configuration dynamique du topic à la déclaration et n'écrit que l'écart (`--add-config` pour les clés ajoutées ou modifiées, `--delete-config` pour les clés retirées) ; une relance sans changement n'écrit rien (« conforme »). Partitions et facteur de réplication contrôlés avant et après, configuration vérifiée à l'identique ; lecture exacte du champ `Topic:` (l'option `--topic` est une regex). Limite documentée : pas de valeur contenant une virgule.
- Compose monte `./infra/kafka/topics.yaml` dans `kafka-init` : une modification s'applique sans reconstruire l'image. Image `kafka-init` ajoutée à la matrice CI (champ `context` par entrée) et check `Image kafka-init` ajouté au ruleset, à réappliquer par l'utilisateur.
- Surprise : une ancre de texte `recommendation-service:` correspondait aussi au `depends_on` d'`edge` ; insertion refaite sur des ancres uniques.
- Vérifié le 2026-11-30 (Compose de zéro) : 7 services, `kafka-init` « Exited (0) » ; `kafka-topics --describe` : 5 topics, 6 partitions, réplication 1, `cleanup.policy` et `retention.ms` conformes. Relance : 5 « présent », aucune création. `retention.ms` à 1 jour dans une copie montée : réaligné, puis remis à 7 jours par le fichier d'origine. Partitions à 3 dans une copie : sortie 1 nommant le topic, et `recommendation-service` / `hospital-registry` restent « Created » (non démarrés). Production vers un topic non déclaré : `UNKNOWN_TOPIC_OR_PARTITION`, topic non créé. `localhost:9092` depuis l'hôte : connexion refusée.

## Plan Change Log

## Review Triage Log

| # | Lens | Location | Finding | Verdict | Route | Evidence |
|---|------|----------|---------|---------|-------|----------|
| 1 | quick | `init-topics.sh` alignement | Écriture de configuration à chaque relance (matrice : « sans modifier ») | medium | patch | Calcul de l'écart avant écriture ; relance vérifiée : 5 « conforme », aucune écriture. |
| 2 | quick | `init-topics.sh` alignement | Clé retirée du fichier jamais supprimée du topic | medium | patch | `--delete-config` des clés en trop ; vérifié : `retention.ms` retiré puis rétabli. |
| 3 | quick | `init-topics.sh` vérification | Réplication jamais vérifiée, partitions non revérifiées | medium | patch | Contrôle avant et après ; réplication 2 déclarée → erreur nommant le topic. |
| 4 | quick | `init-topics.sh` configuration | Valeur contenant une virgule mal traitée | low | rejected | Aucun topic concerné ; limite documentée dans l'en-tête du script plutôt que de la complexité. |
| 5 | quick | `init-topics.sh` describe | `--topic` interprété comme regex | low | patch | Ligne `Topic: <nom>` sélectionnée à l'identique avec `awk`. |
| 6 | quick | `ci.yml` matrice `images` | Image `kafka-init` jamais construite en CI | medium | patch | Entrée de matrice (`context: infra/kafka`) et check requis `Image kafka-init` dans le ruleset. |
| 7 | quick | Dockerfile, ligne `# syntax` | `docker/dockerfile:1` mouvant | low | defer | Motif préexistant dans les quatre Dockerfile ; consigné dans `deferred-work.md`. |
| 8 | quick | `compose.yaml` `kafka-init` | Modification de `topics.yaml` sans effet sans `--build` | low | patch | Fichier du dépôt monté en lecture seule ; vérifié par le retour à la configuration d'origine. |

## Design Notes

`kafka-init` est une image construite (et non `apache/kafka` brute) parce qu'un parseur YAML est nécessaire : le fichier reste la seule déclaration, lu tel quel par `kafka-init` et, plus tard, par les tests Testcontainers (AD-3).

## Verification

**Commands:**
- `docker compose --profile app down -v && docker compose --profile app up -d --build --wait` -- expected: tous les services healthy, `kafka-init` « Exited (0) »
- `docker compose exec kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 --describe` -- expected: 5 topics, 6 partitions, configurations de `topics.yaml`
- `docker compose --profile app up -d --wait` (relance) -- expected: `kafka-init` réussit sans création
- partitions changées à 3 pour un topic dans une copie de `topics.yaml` montée sur `kafka-init` -- expected: sortie non nulle nommant le topic
- `docker compose exec kafka bash -c 'echo x | /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server localhost:9092 --topic non-declare'` -- expected: erreur, topic absent de la liste
- `nc -z localhost 9092` depuis l'hôte -- expected: échec
