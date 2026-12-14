---
epic: epic-socle-plateforme
date: 2026-12-14
verdict: accepted-with-open-items
criteria: declared
headless: false
---

# Rétrospective — epic-socle-plateforme

« Socle de la PoC livré en conteneurs par un pipeline GitHub ». Analyse complète sans priorité (choix de l'utilisateur). Rétrospective tardive : l'epic recommandation, deux stories du backlog et leurs PR (#13 à #29) ont depuis prolongé ce socle ; chaque constat est jugé sur l'état actuel de `develop` (`414d750`).

## Epic summary

| Ticket | Titre | status / state | Plage (baseline → suivante) | Commits hors fusion |
|---|---|---|---|---|
| 1.1 | La liste des spécialités NHS s'affiche dans la page via edge en HTTPS | built / review | `f559992..ec89f82` | 4 (dont renommage meadhead → medhead) |
| 1.2 | Chaque push et PR déclenche un pipeline qui teste, builde et publie ses rapports | built / review | `ec89f82..b3f5fad` | 2 |
| 1.6 | main et develop n'acceptent que des PR à CI verte | built / review | `b3f5fad..5dcd4b5` | 1 |
| 1.3 | hospital-registry démarre en squelette hexagonal avec ses sondes | built / review | `5dcd4b5..63c05f9` | 1 |
| 1.4 | Kafka démarre avec ses cinq topics déclarés | built / review | `63c05f9..958f635` | 1 |
| 1.5 | Les images sont publiées dans GHCR depuis develop et main | built / review | `958f635..1cb50ed` | 1 |
| 1.7 | Le readme explique build, exécution, tests, pipeline et Gitflow | built / review | `1cb50ed..73fba43` | 1 |
| 1.8 | Refactor sweep | built / review | `73fba43..496bafc` (coupée avant la PR #13, première de l'epic suivante) | 1 |

- Ordre des builds (baselines) : 1.1, 1.2, 1.6, 1.3, 1.4, 1.5, 1.7, 1.8 — 1.6 avancée juste après 1.2, conformément à la Decision « 6 dès 2 ».
- `pending_tickets` vide. Les huit tickets restent à `built` (état `review`) : leur passage à `done` revient à Sofia.
- Volume : 72 fichiers, +12 405 lignes hors `_bmad*` (dont 8 970 de `frontend/package-lock.json`, 484 du wrapper Maven, 402 de `specialties.json`).

**Inventaire des preuves**

- Lus : fichier d'epic (Requirements R1–R7, `Done when`), `tickets.toml`, les huit plans (Intent, Review Triage Log, Verification), `git_evidence.py` par plage, `deferred-work.md`.
- Pas de fichier story : aucun ticket n'a été tiré en fichier, la description vient des entrées de `tickets.toml`.
- Journaux de session : `8532608f…jsonl` (planification et story 1.1, 2026-11-16 → 24) et `7ce663b4…jsonl` (stories 1.1 → 1.8, 2026-11-24 → 30), messages de l'utilisateur relus.
- Aucun dossier de run (`<type>-*/`) dans l'epic. Companion d'architecture ouvert seulement pour AD-3 et AD-15 cités.
- Pas de rétrospective précédente : c'est le premier epic de l'initiative.
- Revue du diff (`bmad-review`, lentilles adversarial, edge-case, verification-gap) déléguée à un sous-agent sur `f559992..496bafc` hors lock, wrapper et référentiel, chaque constat confronté à `develop` ; constats revérifiés à la source avant d'être retenus.

## Findings

### Vues agrégées

- **F1 — Deux Dockerfiles Java presque identiques.** `services/hospital-registry/Dockerfile` et `services/recommendation-service/Dockerfile` ne diffèrent que de 15 lignes (module, fichiers copiés) ; cinq commits ont dû modifier les deux à l'identique (`0d0a63d`, `e172c77`, `e45ca1f`, `ab7e31d`, `0fd72cd`). Disposition : *defer* (refactor sweep : Dockerfile unique paramétré par `ARG SERVICE`, ou cible commune). Leçon : dupliquer un fichier de build entre services crée une double maintenance qui grossit à chaque correctif.
- **F2 — `topics.yaml` lu par deux implémentations.** `infra/kafka/init-topics.sh` (Compose) et `KafkaTopics.java` (tests Testcontainers, `services/*/src/test/java/.../support/KafkaTopics.java`) ; seule la seconde est exécutée par des tests. Disposition : *defer*, avec F12/F13.
- **F3 — Tailles.** `readme.md` 276 lignes, `compose.yaml` 241, `ci.yml` 233 : grands mais structurés par sections ; pas de god-class. Disposition : *accept*.
- **F4 — Contrainte non tenue : Playwright non épinglé.** Constraints de l'epic : « les versions d'outillage non encore épinglées (Cucumber-JVM, Testcontainers, Playwright, nginx, Flyway) le sont ici ». Cucumber, Testcontainers, Flyway (`pom.xml`) et nginx (`nginxinc/nginx-unprivileged:1.30.6-alpine`) le sont ; Playwright n'apparaît nulle part (`pom.xml`, `frontend/package.json`). Aucun test de navigateur n'existait dans le socle, d'où le report naturel. Disposition : *spec reconciliation* — reporter la contrainte sur epic-page-recherche.
- **F5 — R2 « sur `develop` et `main` » : publication depuis `main` jamais exercée.** `main` est resté à `2082325` (2026-11-16) : aucune release, aucun run CI sur `main`. La règle d'étiquettes (version finale seulement depuis `main`) n'a été vérifiée que par simulation (plan 1.5, Review Triage Log, HALT résolu). Disposition : *defer* — vérifier à la première release.

### Revue du diff (bmad-review)

- **F6 — Publication `develop` : échecs silencieux et jeu d'images incohérent.** 7 runs de push sur `develop` sur 24 ont échoué alors que la PR était verte (`57f156c`, `97884a3`, `e9f9106`, `a638b56`, `8e27468`, `0798387`, `df11e3b`), tous sur un 429 de Maven Central dans un build d'image. Les checks requis ne portent que sur la PR (`.github/rulesets/gitflow.json`) ; `fail-fast: false` (`ci.yml`, job `images`) publie les autres images, donc `0.1.0-SNAPSHOT` pointe vers des commits différents selon le service. La cause est traitée depuis (stories backlog 1 et 2 ; run de `414d750` vert, images `sha-414d750` téléchargeables) ; l'absence d'alerte et la publication partielle restent. Disposition : *defer* (action 4).
- **F7 — Étiquette de release réécrivable.** `ci.yml`, étape `Étiquettes` : tout push sur `main` avec une version finale repose `${image}:${version}` sans vérifier qu'elle existe ; `osrm-data.yml` a pourtant ce garde (« Étiquette déjà publiée ? »). Disposition : *fix* avant la première release (action 2).
- **F8 — Deux exécutions par commit de PR et checks non stricts.** `on: push: ['**']` + `pull_request`, `strict_required_status_checks_policy: false` : une PR peut être fusionnée sur une base périmée ; constaté une fois sans conséquence (`e45ca1f`, Tests Angular rouge en push, vert en PR). Disposition : *defer* (limiter `push` à `develop`/`main`, ou checks stricts).
- **F9 — Commentaire de concurrence trompeur.** `ci.yml` l. 10-11 : « aucune publication ne soit interrompue » ; un groupe de concurrence ne garde qu'une exécution en attente, un troisième merge rapproché annulerait le deuxième (jamais arrivé). Disposition : *fix* (commentaire, ou groupe par SHA sur `develop`/`main`).
- **F10 — Readme en retard sur le dépôt (R3).** Arborescence (`readme.md` « Organisation du dépôt ») sans `contracts/events/`, `contracts/fixtures/`, `infra/keycloak/`, `infra/osrm/`, `.github/workflows/osrm-data.yml` ; la section « Intégration continue et images » ne présente que `ci.yml`. Disposition : *fix* (action 1).
- **F11 — Dépannage « port 443 pris » incomplet.** `readme.md` l. 195 : `MEDHEAD_EDGE_PORT=8443` sans `MEDHEAD_PUBLIC_URL=https://localhost:8443`, dont dépend l'émetteur Keycloak (`compose.yaml` l. 132, 156) ; la consigne n'est qu'en l. 230. Suivre le dépannage mène à des 401. Disposition : *fix* (action 1).
- **F12 — `kafka-init` : champ manquant mal signalé.** `infra/kafka/init-topics.sh` l. 41-42 : `partitions` ou `replicationFactor` absent donne `null`, passé tel quel à `kafka-topics.sh` ; l'erreur ne nomme pas la clé, et les deux services attendent `service_completed_successfully`. Disposition : *defer*.
- **F13 — Parcours Compose jamais exécuté en CI (R4, R5, premier `Done when`).** Aucun job ne lance `docker compose config` ni `up` : page via `https://localhost`, seul `edge` publié, `/actuator` en 404, healthchecks 8081, `depends_on`. Le risque a grandi : la page publique des spécialités dépend désormais de Keycloak, d'OSRM et de PostgreSQL (`compose.yaml`, `depends_on` de `edge` et `recommendation-service`). Disposition : *defer* (action 3).
- **F14 — Journaux ECS non testés (R6, AD-15).** Aucun test n'analyse une ligne de journal ; vérifié seulement à la main (ci-dessous). Disposition : *defer*.
- **F15 — Port de gestion 8081 non testé.** `ManagementEndpointsTest` force `management.server.port=0` ; Compose et les Dockerfiles codent 8081. Disposition : *defer*, couvert par l'action 3.
- **F16 — Version du générateur OpenAPI en deux endroits.** `frontend/openapitools.json` et `frontend/Dockerfile` (`v7.27.0` aujourd'hui alignés) sans contrôle. Disposition : *defer*.

### Processus (journaux de session)

- **F17 — Check requis `Image kafka-init` oublié à la frontière 1.4 ↔ 1.6.** L'utilisateur l'a relevé (« Pourquoi les deux CI pour kafka ne sont pas marquées required ? », session `7ce663b4`, 2026-11-30 18:23) ; corrigé par la story 1.4 (Review Triage Log n° 6). La liste des checks requis (`gitflow.json`) se maintient à la main. Leçon : ajouter une image à la matrice implique de mettre à jour le ruleset dans la même story.
- **F18 — Les refus de Maven Central ont pesé sur tout le cycle.** Choix initial d'une source unique (wrapper, dépendances, générateur OpenAPI) : relances sur la plupart des PR de #13 à #29 et F6 ; traité par étapes (story 2.8, 2.10, backlog 1 et 2). Leçon : une dépendance réseau de la CI se dote d'un repli dès sa mise en place.
- **F19 — Démarrage sans configuration de l'hôte.** Détour par Docker rootless (session `7ce663b4`, 2026-11-24) ; exigence de l'utilisateur : un relecteur lance le projet avec la seule configuration du dépôt. Tenu : certificat généré dans un conteneur (`edge-cert`), ports configurables (`MEDHEAD_EDGE_PORT`). Disposition : *accept*.

## Behavior verification

Sur la PoC en cours (`develop`, conteneurs sains) et sur GitHub, le 2026-12-14 :

- **R4 / Done when 1** : `https://localhost/` sert la page (`<title>MedHead</title>`, `app-root`) ; `GET /api/v1/specialties` via `edge` → 80 entrées ; `/actuator/health` via `edge` → 404.
- **R5** : seul `edge` publie un port (443) ; les autres services exposent sans publier ; Kafka (9092) injoignable depuis l'hôte.
- **R6** : `/actuator/metrics` sur 8081 → 200 dans `hospital-registry` et `recommendation-service` ; dernière ligne de journal en ECS (`service.name` du service, `ecs.version` 8.11).
- **R1 / Done when 2** : run CI de push `49399197412` (`414d750`) : 6 jobs verts, artefacts `java-test-reports` et `frontend-test-reports`.
- **R2 / Done when 3** : ce run a publié `sha-414d750` et `0.1.0-SNAPSHOT` pour les quatre images ; manifestes `sha-414d750` téléchargeables anonymement (HTTP 200). Publication depuis `main` non exercée (F5).
- **R7 / Done when 4** : ruleset `gitflow-main-develop` actif sur `main` et `develop`, aucun contournement, règles `deletion`, `non_fast_forward`, `pull_request`, `required_status_checks` (Tests Java, Tests Angular, Image frontend / recommendation-service / hospital-registry / kafka-init).
- **R3 / Done when 5** : le readme couvre build, exécution, tests, pipeline et Gitflow (sections « Démarrer la PoC », « Développer et tester », « Intégration continue et images », « Contribuer : workflow Gitflow ») ; écarts F10, F11.
- Constat annexe : `docker compose` refuse toute commande si `.env` ne définit pas les secrets Keycloak (`MEDHEAD_KEYCLOAK_DISPATCHER_PASSWORD`, `MEDHEAD_KEYCLOAK_LOAD_TEST_SECRET`) — comportement voulu de l'epic recommandation, hors de cet epic.

## Previous-retro follow-through

Aucune rétrospective précédente : epic-socle-plateforme est le premier epic de l'initiative. Rien à suivre.

## Action items

Propositions, à appliquer par l'humain :

1. **Readme (F10, F11)** — compléter l'arborescence et la section CI (workflow « Données OSRM »), ajouter `MEDHEAD_PUBLIC_URL` au dépannage du port 443. Propriétaire : Amelia (petite story du backlog).
2. **Avant la première release (F7, F9, F5)** — refuser de republier une étiquette de version existante sur `main` (garde comme `osrm-data.yml`), corriger le commentaire de concurrence, puis vérifier la publication depuis `main` à la première release. Propriétaire : Amelia ; vérification : l'utilisateur à la release.
3. **Test de fumée Compose en CI (F13, F15)** — job qui monte la pile, vérifie la page et `GET /api/v1/specialties` via `https://localhost`, `/actuator` en 404 et les ports publiés. Propriétaire : Sofia (story à placer : backlog ou epic-tenue-en-charge).
4. **Publication cohérente (F6)** — rendre visible l'échec d'un run de push `develop`/`main`, et ne poser `0.1.0-SNAPSHOT` que quand les quatre images ont réussi. Propriétaire : Amelia, avec l'action 3.
5. **Contrainte Playwright (F4)** — spec reconciliation : reporter l'épinglage de Playwright dans les Constraints d'epic-page-recherche. Propriétaire : Sofia.
6. **Travail différé (F1, F2, F8, F12, F14, F16)** — consigner dans `deferred-work.md` pour le prochain refactor sweep. Propriétaire : Amelia.
7. **Leçon F17** — ajouter au readme (section Intégration continue) : toute nouvelle image de la matrice entre dans `gitflow.json` et est réappliquée par `apply.sh` dans la même story. Propriétaire : Amelia, avec l'action 1.
8. **Leçon F18** — toute nouvelle dépendance réseau de la CI ou des images reçoit un repli dès sa mise en place. Propriétaire : Winston (convention d'architecture).

## Decision records

Décisions examinées : règle d'étiquettes GHCR (`-SNAPSHOT` seulement depuis `develop`, version finale seulement depuis `main`, plan 1.5, commit `548f148`) ; `kafka-init` en image construite avec `yq` (plan 1.4, Design Notes, commit `931976c`) ; ruleset versionné et appliqué par `apply.sh` (plan 1.6, `113948a`). Aucune ne passe le test : la règle d'étiquettes est décrite dans `ci.yml` et dans le readme (« Release et hotfix »), les deux autres sont documentées par leurs fichiers. Décision de l'utilisateur (2026-12-14) : aucun ADR ; aucun fichier écrit.

## Acceptance verdict

**accepted-with-open-items** — critères déclarés (R1–R7, `Done when`) ; verdict confirmé par l'utilisateur le 2026-12-14.

- Tous les tickets sont terminés (`pending_tickets` vide).
- Les cinq `Done when` et R1–R7 sont démontrés sur la PoC et sur GitHub (Behavior verification), sauf la publication depuis `main`, jamais exercée faute de release (F5).
- Aucun constat bloquant : la cause des échecs de publication (F6) est traitée ; restent suivis les actions 1 à 8.

## Open questions

- La publication depuis `main` (R2) n'a jamais tourné : la première release est le vrai test (F5, action 2).
- Le test de fumée Compose (action 3) appartient-il à epic-tenue-en-charge, qui montera déjà la pile, ou au backlog ?
