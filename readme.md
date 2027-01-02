# MedHead

Plateforme MedHead : preuve de concept (PoC) d'un service d'intervention d'urgence qui recommande l'hôpital compétent le plus proche et y réserve un lit. Microservices Java (Spring Boot, architecture hexagonale) pilotés par les événements (Kafka), page Angular, le tout livré en conteneurs.

## Sommaire

- [Prérequis](#prérequis)
- [Démarrer la PoC](#démarrer-la-poc)
- [Organisation du dépôt](#organisation-du-dépôt)
- [Développer et tester](#développer-et-tester)
- [Intégration continue et images](#intégration-continue-et-images)
- [Contribuer : workflow Gitflow](#contribuer--workflow-gitflow)
- [Dépannage](#dépannage)
- [Fonctionnalités par epic](#fonctionnalités-par-epic)

## Prérequis

| Pour… | Il faut |
| --- | --- |
| Lancer la PoC | Docker avec Compose, rien d'autre |
| Builder et tester hors conteneur | JDK 25, Node ≥ 22.22.3 (24 recommandé, version de `frontend/.nvmrc`) et Docker pour les tests d'intégration Java (Testcontainers) |
| Proposer un changement | Git et un compte GitHub ayant accès au dépôt ; `gh` (facultatif) |

Maven n'a pas besoin d'être installé : le dépôt fournit le wrapper `./mvnw`, qui télécharge une version épinglée et vérifiée. Les dépendances viennent de Maven Central, ou du miroir officiel de Google quand Maven Central refuse un téléchargement (`.mvn/settings.xml`, chargé par `.mvn/maven.config`) ; les sommes de contrôle sont vérifiées sur les deux.

## Démarrer la PoC

Une seule fois : copier `.env.example` en `.env` (non versionné) et y choisir les deux secrets locaux : `MEDHEAD_POSTGRES_PASSWORD` (base de `hospital-registry`) et `MEDHEAD_KEYCLOAK_DISPATCHER_PASSWORD` (utilisateur de démonstration `dispatcher`). Aucun secret n'est versionné ; sans eux, Compose refuse de démarrer et nomme la variable manquante. `MEDHEAD_KEYCLOAK_ADMIN_PASSWORD` (admin d'amorçage de Keycloak, `temp-admin`) et `MEDHEAD_KEYCLOAK_LOAD_TEST_SECRET` (client `medhead-load-test`) ne servent qu'au profil `load` : tir de charge ([Tenue en charge](#tenue-en-charge)) et démonstration en ligne de commande ci-dessous. Hors de ces usages, laisser `MEDHEAD_KEYCLOAK_ADMIN_PASSWORD` vide : Keycloak démarre alors sans aucun compte d'administration.

```bash
cp .env.example .env   # puis renseigner les secrets
docker compose --profile app up -d --build --wait
```

Ouvrir <https://localhost> et accepter le certificat auto-signé : la page renvoie vers la connexion Keycloak ; se connecter avec `dispatcher` et le mot de passe choisi dans `.env` (voir [Page de recherche](#page-de-recherche)).

Arrêter : `docker compose --profile app down` (ajouter `-v` pour effacer aussi les volumes : certificat, données Kafka et base PostgreSQL).

Ce que la commande démarre :

| Service | Rôle | Joignable depuis l'hôte |
| --- | --- | --- |
| `edge-cert` | génère au premier démarrage le certificat TLS de développement dans le volume `edge-certs` (jamais versionné), puis s'arrête | non |
| `edge` | point d'entrée nginx en TLS : `/` vers `frontend`, `/api/` vers `recommendation-service`, `/auth/realms/medhead/` et `/auth/resources/` vers `keycloak` (le reste de `/auth/` répond 404) | oui, port 443 |
| `frontend` | page Angular servie en statique | via `edge` |
| `recommendation-service` | API REST (`/api/v1/…`) : spécialités et recommandation, depuis sa copie locale des hôpitaux | via `edge` |
| `hospital-registry` | seul écrivain des données hospitalières : importe les jeux factices au démarrage et publie l'état de chaque hôpital sur Kafka | non |
| `postgres` | base PostgreSQL de `hospital-registry`, et de lui seul | non |
| `keycloak` | fournisseur d'identité (realm `medhead`), servi sous `/auth` | via `edge` |
| `routing-service` | OSRM : distances routières sur l'extrait OpenStreetMap du Grand Londres (image `medhead-osrm-data`) | non |
| `kafka` | bus d'événements (KRaft, un nœud, auto-création des topics désactivée) | non |
| `kafka-init` | crée ou aligne les topics de `infra/kafka/topics.yaml`, puis s'arrête ; les services l'attendent | non |

Seul `edge` publie un port. Actuator (sondes et métriques, port 8081 de chaque service Java) n'est jamais routé par `edge`, et les services du réseau `backend` n'ont aucune sortie hors de Docker.

Configuration : `.env` (copié de `.env.example`) porte le mot de passe de la base et surcharge les valeurs par défaut, par exemple `MEDHEAD_EDGE_PORT` (port HTTPS publié) ou `MEDHEAD_IMAGE_TAG` (étiquette des images construites localement, jamais `latest`). Les services sont configurés uniquement par des variables `MEDHEAD_<SERVICE>_<CLÉ>`.

Topics Kafka : ils sont déclarés une seule fois dans `infra/kafka/topics.yaml`, monté dans `kafka-init` ; une modification s'applique au prochain démarrage, sans reconstruire d'image. `kafka-init` n'écrit que l'écart de configuration et échoue si le nombre de partitions ou le facteur de réplication d'un topic existant change : ils ne changent jamais, il faut alors créer un topic `.v<n+1>`.

## Organisation du dépôt

```text
contracts/
  openapi/medhead-api.yaml   contrat REST, source de vérité du code serveur et du client Angular
  reference/                 référentiel des spécialités NHS (specialties.json)
services/
  recommendation-service/    service Spring Boot (domain/ application/ adapters/{in,out}/)
  hospital-registry/         service Spring Boot, même structure
frontend/                    application Angular, image nginx statique
tests/e2e/                   parcours de bout en bout Playwright, contre la pile Compose
infra/
  edge/                      configuration nginx et script du certificat de développement
  kafka/                     topics.yaml, script et image de kafka-init
  prometheus/, grafana/      supervision de la tenue en charge : collecte, source et tableau de bord provisionnés
.github/
  workflows/ci.yml           pipeline
  rulesets/                  protections de main et develop (gitflow.json, apply.sh)
compose.yaml                 démarrage de la PoC
pom.xml, mvnw                POM parent (versions épinglées) et wrapper Maven
specs/                       exigences et documents d'architecture de référence (dont la table des spécialités NHS)
_bmad-output/                initiatives, architecture et arbre des tickets (epics, stories et leurs plans)
_bmad/, .claude/, .agents/   outillage BMad et configuration des agents
```

Chaque service Java suit l'architecture hexagonale : `domain` ne dépend que de Java, `application` porte les cas d'usage et les ports, les adaptateurs dépendent de l'application et jamais les uns des autres. Un test ArchUnit (`ArchitectureTest`) le vérifie dans chaque service.

Le code serveur Spring et le client Angular sont générés depuis `contracts/openapi/medhead-api.yaml` à chaque build et ne sont pas versionnés : modifier le contrat suffit pour changer les deux.

## Développer et tester

Tous les tests, depuis la racine du dépôt :

```bash
./mvnw -B verify
cd frontend && npm ci && npm run test:ci && npm run build
```

| Commande | Effet |
| --- | --- |
| `./mvnw -B verify` | build et tests Java de tous les modules (JUnit, ArchUnit, contrat OpenAPI, intégration PostgreSQL, Kafka, OSRM et Keycloak par Testcontainers, qui exige Docker) ; rapports dans `services/*/target/surefire-reports/` |
| `npm ci` (dans `frontend/`) | installe les dépendances et génère le client OpenAPI |
| `npm run test:ci` | tests Vitest une fois, avec rapport JUnit dans `frontend/test-results/` |
| `npm test` | tests Vitest en mode surveillance |
| `npm run build` | build de production dans `frontend/dist/` |

Développer sans Docker, dans deux terminaux ouverts à la racine du dépôt (chaque commande reste au premier plan) :

```bash
# terminal 1 : le service, sur 8080 (API) et 8081 (Actuator)
./mvnw -pl services/recommendation-service spring-boot:run
```

```bash
# terminal 2 : le serveur de développement Angular, qui relaie /api vers localhost:8080 (frontend/proxy.conf.json)
cd frontend && npm start
```

La page est alors sur <http://localhost:4200> ; les sondes du service sur <http://localhost:8081/actuator/health>. La page exige une connexion Keycloak servie par la même origine, que le serveur de développement ne relaie pas : la connexion n'aboutit pas sur ce port ; le parcours complet se vérifie sur la PoC démarrée par Compose.

Tests de bout en bout (Playwright 1.66.0, Chromium) : ils passent par `edge` et la vraie page de connexion Keycloak, contre la PoC démarrée par Compose (voir [Démarrer la PoC](#démarrer-la-poc)). Depuis la racine du dépôt :

```bash
cd tests/e2e
npm ci
npx playwright install chromium   # une fois ; ajouter --with-deps sur une machine sans les bibliothèques du navigateur
MEDHEAD_KEYCLOAK_DISPATCHER_PASSWORD=<mot de passe de .env> npx playwright test
# port d'edge autre que 443 : ajouter MEDHEAD_PUBLIC_URL=<valeur de .env>, par exemple https://localhost:8443
```

| Scénario | Vérifie |
| --- | --- |
| `fred-brooks.spec.ts` | connexion de `dispatcher` par la page Keycloak, cardiologie à `51.4990, -0.1190` : « Hôpital Fred Brooks » affiché avec distance et lits (aucun nombre supposé), et rien de l'urgence dans l'URL, le stockage ou les cookies |
| `logout.spec.ts` | nom de l'utilisateur dans l'en-tête, « Se déconnecter » : connexion redemandée, plus de jeton, page vide après reconnexion |
| `no-hospital.spec.ts` | `vascular-surgery` à `51.4990, -0.1190` : « Aucun hôpital disponible » et son motif, aucun résultat |
| `smoke.spec.ts` | `/actuator`, `/actuator/health` et la console d'administration Keycloak `/auth/admin/` répondent 404 via `edge` |

L'URL visée est `MEDHEAD_PUBLIC_URL` (défaut <https://localhost>) ; le certificat auto-signé n'est accepté que par Playwright. Un test rouge n'est jamais relancé (`retries: 0`). Chaque recherche réussie réserve un lit : des exécutions répétées sur une même pile finissent par épuiser les lits de cardiologie (« Aucun hôpital disponible », motif « aucun lit disponible ») ; `docker compose restart hospital-registry` recharge les jeux. La CI part toujours d'une pile neuve. Rapport HTML dans `tests/e2e/playwright-report/` (`npx playwright show-report`), avec capture d'écran et trace des échecs ; rapport JUnit dans `tests/e2e/results/`.

## Intégration continue et images

Chaque push et chaque pull request, sur toute branche, lancent le workflow `CI` (`.github/workflows/ci.yml`) :

1. **Tests Java** : `./mvnw -B verify`.
2. **Tests Angular** : `npm ci`, `npm run test:ci`, `npm run build`.
3. **Tests E2E**, après les deux jobs de tests : génère un `.env` depuis `.env.example` avec des secrets aléatoires propres à l'exécution (masqués dans les journaux, jamais versionnés), démarre la pile neuve comme le readme (`docker compose --profile app up -d --build --wait`, images reconstruites), échoue si un service ne devient pas sain, vérifie que seul `edge` publie un port (`MEDHEAD_EDGE_PORT`, 18443 en CI, le 443 du runner étant parfois pris), lance Playwright (`tests/e2e/`), puis arrête la pile et efface ses volumes.
4. **Image** de chaque service (`frontend`, `recommendation-service`, `hospital-registry`, `kafka-init`), construite seulement si les deux jobs de tests passent ; elle ne dépend pas des tests E2E, qui bloquent le merge par la règle de branche.

Les rapports JUnit sont résumés sur la page de l'exécution (onglet Actions) et téléchargeables en artefacts `java-test-reports`, `frontend-test-reports` et `e2e-test-reports` (rapport HTML Playwright avec captures et traces des échecs), même quand un test échoue. Le masquage ne vaut que pour les journaux : la trace et le contexte d'erreur d'un échec peuvent contenir le mot de passe de `dispatcher` saisi sur la page de connexion. En CI, ce mot de passe est généré pour l'exécution et la pile est détruite en fin de job, il ne donne accès à rien ; en local, les rapports (`tests/e2e/playwright-report/`, `tests/e2e/test-results/`) peuvent contenir celui de `.env` et ne se partagent pas. Quand le job « Tests E2E » échoue, les journaux de la pile sont publiés en artefact `e2e-compose-logs`.

Sur un push vers `develop` ou `main` (merge d'une PR), chaque image est publiée dans GHCR sous `ghcr.io/<owner>/medhead-<service>`, étiquetée `sha-<court>` et avec la version du POM racine, jamais `latest`. Une version `-SNAPSHOT` n'est posée que depuis `develop`, une version finale que depuis `main`. Ailleurs, les images sont seulement construites.

## Contribuer : workflow Gitflow

### Branches

| Branche | Rôle | Part de | Fusionne dans |
| --- | --- | --- | --- |
| `main` | versions publiées | — | — |
| `develop` | intégration continue des changements | `main` | — |
| `feature/<sujet>` | fonctionnalité, story | `develop` | `develop` |
| `fix/<sujet>` | correction d'anomalie | `develop` | `develop` |
| `docs/<sujet>`, `chore/<sujet>` | documentation, maintenance | `develop` | `develop` |
| `release/x.y.z` | préparation d'une version | `develop` | `main`, puis `develop` |
| `hotfix/x.y.z` | correction urgente d'une version publiée | `main` | `main`, puis `develop` |

Nommer `<sujet>` en kebab-case, préfixé par le numéro d'issue ou de story quand il existe : `feature/story-1-3-hospital-registry`, `fix/42-tri-des-hopitaux`.

### Commits

Format [Conventional Commits](https://www.conventionalcommits.org/fr/), message en français : `feat:`, `fix:`, `docs:`, `ci:`, `chore:`, `refactor:`, `test:`. Exemple : `feat: démarrer Kafka avec ses cinq topics déclarés`.

### Proposer un changement

```bash
git switch develop && git pull
git switch -c feature/<sujet>
# … modifications, tests verts en local …
git push -u origin feature/<sujet>
gh pr create --base develop
```

Une PR vers `develop` (ou `main` pour une release ou un hotfix) ne peut être fusionnée que si les checks requis sont verts.

### Protections de `main` et `develop`

Le ruleset versionné `.github/rulesets/gitflow.json` impose sur les deux branches :

- PR obligatoire, aucun push direct ;
- checks requis, sur une branche à jour avec sa cible : `Tests Java`, `Tests Angular`, `Tests E2E`, `Image frontend`, `Image recommendation-service`, `Image hospital-registry`, `Image kafka-init` ;
- ni push forcé ni suppression, aucun contournement (administrateurs compris).

Un administrateur l'applique ou le met à jour avec `.github/rulesets/apply.sh`, qui active aussi l'auto-merge du dépôt (prérequis : `gh` authentifié et `jq`). Le script envoie le `gitflow.json` de la branche courante : le lancer depuis une branche à jour, sinon il retire les checks ajoutés depuis. Un nouveau job requis s'ajoute dans le même changement que le job lui-même.

### Construction d'un epic par l'agent

Depuis l'epic « page de recherche », la validation humaine se fait par epic, pas par PR :

1. Les plans de toutes les stories (sauf le refactor sweep, planifié à son démarrage) arrivent dans une seule PR, relue, corrigée et fusionnée par un humain. Le bloc « Intent » de chaque plan ne change plus sans lui.
2. L'agent construit les stories à la chaîne : branche depuis `develop`, code, vérifications du plan, revue (approfondie pour les stories à risque `high`, rapide sinon), tri des constats, PR, puis `gh pr merge --auto` : GitHub ne fusionne qu'une fois les checks requis verts sur une branche à jour. L'agent contrôle ensuite l'exécution CI de `develop` avant la story suivante.
3. L'agent s'arrête sans fusionner, et demande, quand un constat sérieux de revue reste non corrigé, qu'un test échoue sans cause comprise, que le changement touche la sécurité, les secrets, le ruleset ou les workflows de publication, ou que le périmètre ou l'Intent d'un plan ne tient plus. Il ne relance un job qu'une fois, après lecture de son journal, pour une cause d'infrastructure.
4. Un point d'étape humain peut être fixé en milieu d'epic ; en fin d'epic, refactor sweep puis rétrospective, dont l'humain rend le verdict.

`main` reste fusionnée par un humain (releases et hotfixes).

### Release et hotfix

Release, depuis `develop` à jour :

```bash
git switch -c release/0.1.0
./mvnw -B org.codehaus.mojo:versions-maven-plugin:2.25.3:set -DnewVersion=0.1.0 -DprocessAllModules=true -DgenerateBackupPoms=false
git commit -am "chore: version 0.1.0"
git push -u origin release/0.1.0
gh pr create --base main
```

Après le merge dans `main` (qui publie les images `0.1.0`), fusionner `main` dans `develop` par une PR, puis passer `develop` à la version suivante (`0.2.0-SNAPSHOT`) avec la même commande, dans une PR `chore/`.

Hotfix : même démarche depuis `main` (`hotfix/0.1.1`, version `0.1.1`), PR vers `main`. Puis reporter `main` dans `develop` par une PR en **gardant la version `-SNAPSHOT` de `develop`** dans les trois POM (résoudre le conflit en faveur de `develop`) : avec une version finale, `develop` ne publierait plus son étiquette de version.

La version du POM racine est la seule source de version du dépôt : la commande ci-dessus met à jour le POM racine et le `<parent>` de chaque module.

## Dépannage

| Symptôme | Cause et solution |
| --- | --- |
| `Detected JDK … is version 21 … not in the allowed range [25,)` | La règle `requireJavaVersion` du `maven-enforcer-plugin` (`pom.xml`) exige Java 25, et Maven tourne sur un autre JDK. Installer un JDK 25 (par exemple Temurin 25) et pointer `JAVA_HOME` dessus : `export JAVA_HOME=/chemin/vers/jdk-25` puis `export PATH="$JAVA_HOME/bin:$PATH"` (à ajouter à `~/.bashrc` pour le rendre permanent). Vérifier avec `java -version`. |
| Le port 443 est pris, ou refusé avec Docker rootless | Dans `.env`, définir `MEDHEAD_EDGE_PORT=8443`, puis ouvrir <https://localhost:8443>. |
| Avertissement de certificat dans le navigateur | Normal : certificat auto-signé de développement. Pour le régénérer : `docker compose --profile app down -v`. |
| `hospital-registry` redémarre en boucle, journaux « password authentication failed » | PostgreSQL n'applique `MEDHEAD_POSTGRES_PASSWORD` qu'à la création de son volume : le mot de passe a changé depuis. Recréer la base (elle ne contient que les jeux factices, réimportés au démarrage) avec les données Kafka : `docker compose --profile app down`, puis `docker volume rm medhead_postgres-data medhead_kafka-data`. Supprimer la base seule fait repartir les versions des hôpitaux à 1 alors que les topics gardent les plus récentes : recommendation-service ignorerait alors toute mise à jour. |
| `kafka-init` échoue et les services Java ne démarrent pas | Lire `docker compose logs kafka-init` : un topic existant a un autre nombre de partitions ou facteur de réplication que `topics.yaml`. Revenir à la déclaration, ou créer un topic `.v<n+1>`. |
| Job **Tests Angular** rouge avec « Request failed with status code 429 » | Limitation de débit de Maven Central pendant le téléchargement du générateur OpenAPI par `npm ci`. Relancer le job. |
| `ng test` ou `ng build` refuse la version de Node (`npm ci` n'affiche qu'un avertissement `EBADENGINE`) | Angular CLI exige Node ≥ 22.22.3. Utiliser la version de `frontend/.nvmrc` (24) : `nvm install` puis `nvm use` dans `frontend/`. |

## Fonctionnalités par epic

Chaque epic complète sa section quand il livre.

### Socle de la plateforme

Livré :

- monodépôt Maven et Angular, versions épinglées, contrat OpenAPI et code généré des deux côtés ;
- liste des spécialités NHS de bout en bout : `GET /api/v1/specialties` (`recommendation-service`) affichée par la page Angular, via `edge` en HTTPS ;
- `recommendation-service` et `hospital-registry` en architecture hexagonale, sondes et métriques sur 8081, journaux ECS ;
- Kafka et ses cinq topics déclarés (`kafka-init`) ;
- pipeline GitHub Actions avec rapports de tests, publication des images dans GHCR, protections Gitflow de `main` et `develop`.

### Recommandation d'hôpital

Livré :

- `hospital-registry` importe au démarrage les hôpitaux factices de `contracts/fixtures/` (par défaut quatre jeux, tous dans le Grand Londres : `scenario.json` avec Fred Brooks, Julia Crusher et Beverly Bashir ; `road-vs-crow.json`, `tie.json` et `no-bed.json`, décrits plus bas), choisis par `MEDHEAD_HOSPITAL_REGISTRY_FIXTURES`. Il les enregistre dans PostgreSQL (schéma géré par Flyway) et publie l'état complet de chaque hôpital sur deux topics compactés : `medhead.hospitals.hospital-profile-changed.v1` (nom, position, spécialités) et `medhead.beds.hospital-capacity-changed.v1` (lits disponibles).
- Publication fiable par outbox : chaque changement est écrit avec sa ligne d'outbox dans une même transaction, puis un relais unique l'envoie à Kafka dans l'ordre. Le relais envoie un lot entier sans attendre chaque accusé, attend ensuite tous les accusés et ne marque relayées que les lignes accusées sans trou depuis le début du lot : une ligne en échec et celles qui la suivent repartent au cycle suivant, dans l'ordre (doublons possibles sur Kafka, reconnus par leur identifiant CloudEvents). Un lot plein enchaîne aussitôt sur le suivant. Réglages : `MEDHEAD_HOSPITAL_REGISTRY_OUTBOX_BATCH_SIZE` (lignes par lot, `1000` par défaut, de 1 à 10 000), `MEDHEAD_HOSPITAL_REGISTRY_OUTBOX_SEND_TIMEOUT` (attente des accusés d'un lot, `5s`) et `MEDHEAD_HOSPITAL_REGISTRY_OUTBOX_POLL_INTERVAL` (pause entre deux cycles, `200ms`). Au tir de 800 req/s, moins de 300 lignes attendent leur relais à tout instant. Les événements sont au format CloudEvents (en-têtes `ce_*`), clé `hospitalId`, avec une `version` croissante par hôpital et par topic ; leurs JSON Schema sont dans `contracts/events/`. Un redémarrage avec les mêmes données ne publie rien. Chaque minute, une purge supprime par lots les lignes relayées depuis plus d'une heure, les plus anciennement relayées d'abord, par un index partiel des lignes relayées ; une ligne non relayée n'est jamais supprimée. La rétention se règle par `MEDHEAD_HOSPITAL_REGISTRY_OUTBOX_PURGE_RETENTION` (`1h` par défaut, par exemple `1m` pour vérifier la purge après un tir).

- `recommendation-service` tient en mémoire une copie locale de l'état des hôpitaux, reconstruite depuis ces deux topics à chaque démarrage ; il ne se déclare prêt (readiness) qu'une fois la copie rattrapée. Il sert `POST /api/v1/recommendations` : l'hôpital le plus proche qui offre la spécialité avec au moins un lit disponible. Les cinq candidats les plus proches à vol d'oiseau sont départagés par la distance réellement à parcourir, calculée par `routing-service` (OSRM) ; si OSRM ne répond pas dans le délai (80 ms par défaut), le plus proche à vol d'oiseau est retenu, sa distance multipliée par 1,3, et la réponse porte `degraded: true`. Un disjoncteur protège l'appel : après 50 % d'échecs sur les 10 derniers appels, OSRM n'est plus interrogé pendant `MEDHEAD_RECOMMENDATION_SERVICE_ROUTING_BREAKER_OPEN_DURATION` (5 s par défaut) et les recommandations restent à vol d'oiseau, puis deux appels d'essai le referment. Au démarrage, le service préchauffe OSRM sur toute la zone couverte et son envoi Kafka avant de se déclarer prêt (voir [Tenue en charge](#tenue-en-charge)). Avec Kafka coupé, la recommandation est renvoyée dans le délai avec `reservation: "not-requested"`. Ces pannes sont démontrées par `ResilienceTest`, qui met en pause un OSRM et un Kafka dédiés. Règles de décision : à distance égale (au mètre près), l'hôpital ayant le plus de lits disponibles l'emporte, puis le nom dans l'ordre alphabétique (jeu `tie` : trois hôpitaux au même point de Camden, Hôpital Babbage recommandé). Les refus sont des Problem Details (RFC 9457) en 422, distingués par leur `type` : `urn:medhead:problem:unknown-specialty` (spécialité absente du référentiel NHS), `urn:medhead:problem:location-out-of-area` (position hors de la zone couverte, `contracts/fixtures/bbox.json`), `urn:medhead:problem:no-hospital-available` avec sa `reason`, `specialty-not-offered` ou `no-bed-available` (jeu `no-bed`). Une requête mal formée reste un 400. Les coordonnées voyagent dans le corps de la requête et ne sont ni conservées ni journalisées.
- Les critères métier sont des scénarios Cucumber en français, dans `services/recommendation-service/src/test/resources/features/`, exécutés par `./mvnw verify` et rapportés avec les autres tests.

Réservation (AD-5) : chaque recommandation publie une demande de réservation de lit, `medhead.beds.bed-reservation-requested.v1` (CloudEvents, clé `hospitalId`, `{recommendationId, hospitalId, specialty, requestedAt}`, sans coordonnées, JSON Schema dans `contracts/events/`). La réponse porte le même `recommendationId` et `reservation` : `requested` si Kafka a accusé réception dans le délai (`MEDHEAD_RECOMMENDATION_SERVICE_PUBLISH_TIMEOUT`, 50 ms par défaut), sinon `not-requested`, la recommandation restant valable ; le compteur `medhead.reservation.publish.failures` mesure ces échecs (port de gestion 8081 : `/actuator/metrics`, et `medhead_reservation_publish_failures_total{service="recommendation-service"}` sur `/actuator/prometheus`). Un refus ne publie rien.

`hospital-registry` décide de chaque demande (groupe `hospital-registry`) sur la base primaire, dans une seule transaction : il décompte un lit sous verrouillage optimiste (jamais sous zéro), retient l'identifiant CloudEvents de la demande (`processed_event`, un doublon n'est traité qu'une fois) et écrit dans l'outbox `medhead.beds.bed-reservation-confirmed.v1` puis la nouvelle capacité, ou `medhead.beds.bed-reservation-rejected.v1` (`reason` : `no-bed-available`, `unknown-hospital`). La copie locale de `recommendation-service` reçoit la capacité décrémentée : après deux demandes de cardiologie près de Fred Brooks (2 lits), la troisième reçoit `no-hospital-available`. Redémarrer `hospital-registry` réimporte les jeux et rend leurs lits. `MEDHEAD_HOSPITAL_REGISTRY_BED_REPLENISH=true` (profils de test et de charge) remet la capacité du dernier import après chaque confirmation. Un message illisible est ignoré (avertissement sans son contenu) ; une erreur de base est retentée chaque seconde, sans perte. Les demandes sont consommées par `MEDHEAD_HOSPITAL_REGISTRY_RESERVATIONS_CONCURRENCY` consommateurs (`6` par défaut, de 1 à 6, le nombre de partitions du topic ; une valeur hors de ces bornes empêche le démarrage) : chaque partition n'est lue que par un consommateur, demande après demande, donc les demandes d'un même hôpital (clé `hospitalId`) restent décidées dans leur ordre d'arrivée, et l'offset d'une demande n'est validé qu'après sa transaction. Chaque consommateur tient une connexion du pool d'écriture pendant sa transaction ; ce pool se règle par `MEDHEAD_HOSPITAL_REGISTRY_DB_WRITE_POOL_SIZE` (`10` par défaut : six consommateurs, le relais, les deux purges et la sonde de santé).

Authentification (AD-10) : la recommandation exige un jeton d'accès Keycloak, realm `medhead` (`infra/keycloak/medhead-realm.json`, versionné sans secret, importé au démarrage). Le jeton doit avoir pour émetteur l'URL publique (`MEDHEAD_PUBLIC_URL`, par défaut `https://localhost`, suivie de `/auth/realms/medhead`), l'audience `medhead-api` et le rôle `emergency-dispatcher` ; sinon 401 (sans jeton valide) ou 403 (sans le rôle), en Problem Details. `recommendation-service` lit les clés de signature par l'adresse interne de Keycloak. `GET /api/v1/specialties` reste public. Clients : `medhead-frontend` (page Angular, Authorization Code avec PKCE) ; utilisateur de démonstration `dispatcher`. Le client `medhead-load-test` (`client_credentials`, jeton de 30 min, audience `medhead-api`, rôle `emergency-dispatcher`) n'est pas dans le realm importé : il n'existe qu'avec le profil Compose `load`, dont le service ponctuel `keycloak-load-test-client` l'ajoute depuis `infra/keycloak/medhead-load-test.json` (versionné sans secret ; import partiel en `OVERWRITE` : relancé, il ne crée pas de doublon) avec le secret `MEDHEAD_KEYCLOAK_LOAD_TEST_SECRET` de `.env`. Il s'authentifie avec l'admin d'amorçage de Keycloak (`temp-admin`, nom par défaut de Keycloak, mot de passe `MEDHEAD_KEYCLOAK_ADMIN_PASSWORD`, créé à la création du conteneur `keycloak` si la variable est définie) et refuse de démarrer, sans rien créer, si l'un des deux secrets est vide, en nommant la variable. Sans le profil `load`, une demande `client_credentials` pour `medhead-load-test` est refusée (aucun jeton). Keycloak n'a pas de volume : le client ajouté disparaît à la recréation du conteneur `keycloak`. `edge` n'expose que le realm `medhead` et les ressources de ses pages de connexion : ni console d'administration, ni realm `master`. Après 5 mots de passe erronés, un compte est verrouillé 60 s, puis plus longtemps à chaque nouvelle série d'échecs (15 min au plus) ; deux échecs à moins d'une seconde d'intervalle le verrouillent aussi 60 s (contrôle de connexion rapide de Keycloak). Si `MEDHEAD_EDGE_PORT` n'est pas 443, ajuster `MEDHEAD_PUBLIC_URL` (par exemple `https://localhost:8443`).

Demander une recommandation en ligne de commande (urgence cardiologique près de l'hôpital Fred Brooks) : ajouter d'abord le client `medhead-load-test` à la pile de démonstration avec le profil `load` (`.env` avec `MEDHEAD_KEYCLOAK_ADMIN_PASSWORD` et `MEDHEAD_KEYCLOAK_LOAD_TEST_SECRET` ; si `keycloak` a été créé avant que `MEDHEAD_KEYCLOAK_ADMIN_PASSWORD` soit défini, Compose le recrée d'abord, neuf, puisque sa configuration a changé), puis demander le jeton :

```bash
docker compose --profile load run --rm keycloak-load-test-client
set -a; . ./.env; set +a   # MEDHEAD_KEYCLOAK_LOAD_TEST_SECRET
TOKEN=$(curl -sk https://localhost/auth/realms/medhead/protocol/openid-connect/token \
  -d grant_type=client_credentials -d client_id=medhead-load-test \
  -d client_secret="$MEDHEAD_KEYCLOAK_LOAD_TEST_SECRET" | jq -r .access_token)
curl -sk -X POST https://localhost/api/v1/recommendations \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"specialty":"cardiology","latitude":51.499,"longitude":-0.119}'
```

La distance routière l'emporte sur le vol d'oiseau (jeu `road-vs-crow`, de part et d'autre de la Tamise) : depuis Thamesmead, l'hôpital de Beckton est le plus proche à vol d'oiseau (3,5 km) mais à 10 km par la route ; l'hôpital de Plumstead, à 6,8 km par la route, est recommandé.

```bash
curl -sk -X POST https://localhost/api/v1/recommendations \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"specialty":"neurosurgery","latitude":51.5040,"longitude":0.1160}'
```

Image de données OSRM : `infra/osrm/Dockerfile` télécharge l'extrait Geofabrik du Grand Londres du 1er janvier 2026 (instantané conservé, vérifié par sa somme sha256), le prétraite (profil voiture, algorithme MLD) et sert OSRM 26.11.0. Le workflow « Données OSRM » (`.github/workflows/osrm-data.yml`) la publie dans GHCR sous `ghcr.io/<owner>/medhead-osrm-data:2026-12-14.1`, à la main ou à chaque push modifiant `infra/osrm/`. Le package est public : Compose et les tests la récupèrent sans connexion. Emprise de l'extrait : `contracts/fixtures/bbox.json`, où se trouve tout jeu factice. OSRM tourne au niveau de journal `WARNING` : au niveau par défaut, il journaliserait chaque requête avec les coordonnées de l'urgence. Changer l'image impose une nouvelle étiquette `OSRM_DATA_TAG` (une étiquette déjà publiée n'est jamais réécrite, sauf republication demandée à la main), reportée dans `compose.yaml` et `support/Containers.java` ; changer d'extrait demande en plus `OSRM_EXTRACT_URL`, la somme sha256 de `ADD --checksum` et `OSRM_EXTRACT_DATE`. Pour construire l'image en local : `docker build infra/osrm -t ghcr.io/antoinelabard/medhead-osrm-data:2026-12-14.1`.

Voir les événements publiés :

```bash
docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server localhost:9092 \
  --topic medhead.hospitals.hospital-profile-changed.v1 --from-beginning --timeout-ms 5000 \
  --property print.key=true --property print.headers=true
```

Remplacer le topic par `medhead.beds.bed-reservation-confirmed.v1`, `medhead.beds.bed-reservation-rejected.v1` ou `medhead.beds.hospital-capacity-changed.v1` pour suivre le cycle de réservation.

Les tests d'intégration et les scénarios démarrent PostgreSQL, Kafka, OSRM et Keycloak avec Testcontainers : Docker doit être disponible pour `./mvnw verify`.

### Page de recherche

Livré :

- connexion obligatoire (AD-10) : au démarrage, la page vérifie la session Keycloak (`angular-auth-oidc-client` 22.0.3, client public `medhead-frontend`, Authorization Code avec PKCE S256) ; sans session, elle renvoie vers la page de connexion du realm `medhead`, puis l'utilisateur revient sur la page. L'émetteur est déduit de l'origine de la page (`<origine>/auth/realms/medhead`) : la même image `frontend` vaut pour toute valeur de `MEDHEAD_PUBLIC_URL`, tant que la page est servie par `edge` ;
- session : l'en-tête affiche le nom de la personne connectée (prénom et nom, sinon son identifiant) et un bouton « Se déconnecter ». Le jeton d'accès (5 min) est renouvelé en silence 30 s avant son expiration par le jeton de rafraîchissement, sans iframe (fiable même quand le navigateur bloque les cookies tiers). Si le renouvellement est refusé ou si l'API répond 401, la session locale est effacée et l'utilisateur repart vers la connexion ; il revient sur une page vide. « Se déconnecter » ferme la session Keycloak, efface la session locale et le formulaire, puis Keycloak ramène sur la page, qui redemande la connexion ;
- jamais de boucle de redirections : un retour de connexion en erreur (`error=` dans l'adresse, code périmé ou rejoué), Keycloak injoignable, ou un nouveau 401 juste après une reconnexion affichent « Connexion impossible. » et un bouton « Réessayer », qui relance une connexion neuve. L'adresse est nettoyée : recharger la page ne rejoue pas le retour en échec ;
- formulaire de recherche : spécialité (liste du référentiel, regroupée), latitude et longitude, bouton « Rechercher ». La page appelle `POST /api/v1/recommendations` par le client généré depuis le contrat, coordonnées dans le corps ;
- saisie vérifiée avant tout appel : spécialité choisie, latitude de -90 à 90 et longitude de -180 à 180, nombres décimaux avec point ou virgule. « Rechercher » reste inactif tant que la saisie est invalide, et chaque champ fautif dit pourquoi (« latitude requise », « latitude entre -90 et 90 », « nombre décimal attendu »). La zone couverte reste vérifiée par l'API (`location-out-of-area`) ;
- bouton « Ma position » : demande la position au navigateur au clic seulement (jamais au chargement, délai de 10 s), remplit les deux champs arrondis à 4 décimales sans lancer la recherche. Refus, position indisponible, délai dépassé ou navigateur sans géolocalisation sont signalés, et la saisie manuelle reste possible. Le navigateur n'offre la géolocalisation qu'en HTTPS, fourni par `edge`. La position ne quitte pas le formulaire ;
- résultat : nom de l'hôpital, distance en kilomètres arrondie au dixième, lits disponibles, la mention « distance estimée à vol d'oiseau » quand la réponse est `degraded`, et « aucune réservation de lit n'a pu être demandée » quand elle est `not-requested` ;
- refus et échecs : la page lit les Problem Details du contrat (refus 422, par leur `type` et leur `reason`) et affiche un message en français : « Aucun hôpital disponible » avec son motif, « aucun hôpital ne propose cette spécialité » (`specialty-not-offered`) ou « aucun lit disponible » (`no-bed-available`) ; « Position hors de la zone couverte » (`location-out-of-area`) ; « Spécialité inconnue » (`unknown-specialty`). Un `type` ou un motif inconnu affiche un message générique (« Demande refusée ») avec le `title` de l'API ; le `detail` brut n'est jamais affiché, ni aucune coordonnée. Un 401 relance la connexion (voir session ci-dessus). Toute autre erreur HTTP ou réseau, ou une réponse illisible, affiche « Service indisponible, réessayer. ». Un nouveau résultat ou une nouvelle erreur remplace toujours le précédent.

Parcours (PoC démarrée, voir [Démarrer la PoC](#démarrer-la-poc)) :

1. ouvrir <https://localhost> (ou l'URL de `MEDHEAD_PUBLIC_URL`) ;
2. se connecter avec `dispatcher` et le mot de passe `MEDHEAD_KEYCLOAK_DISPATCHER_PASSWORD` de `.env` ;
3. choisir « Cardiologie », saisir `51.4990` et `-0.1190`, puis « Rechercher » : l'Hôpital Fred Brooks s'affiche avec sa distance et ses lits disponibles.

Autre parcours : choisir « Chirurgie vasculaire » aux mêmes coordonnées : « Aucun hôpital disponible » s'affiche avec le motif « aucun hôpital ne propose cette spécialité ». Avec « Génétique clinique » à `51.5000`, `-0.1000` (jeu `no-bed`), le motif est « aucun lit disponible ».

Ces parcours sont vérifiés de bout en bout par les scénarios Playwright `tests/e2e/fred-brooks.spec.ts` et `tests/e2e/no-hospital.spec.ts`, et la déconnexion par `tests/e2e/logout.spec.ts`, exécutés par le job CI « Tests E2E » sur une pile neuve (voir [Développer et tester](#développer-et-tester)).

Le jeton n'accompagne que les appels de la page vers `/api/` (intercepteur de la bibliothèque) ; il est gardé dans le `sessionStorage` de l'onglet, comme le prévoit la bibliothèque. Ni les coordonnées ni la recommandation ne sont écrites dans le stockage du navigateur, un cookie ou l'URL ; le seul ajout de la page est un marqueur sans donnée (`medhead.reconnecting`), posé pendant une reconnexion pour détecter une boucle. Les réglages de session du realm (durées des jetons, client `medhead-frontend` avec jetons de rafraîchissement actifs par défaut) restent ceux en place : jeton d'accès de 5 min, autres durées par défaut de Keycloak.

### Tenue en charge

En cours (premier tir, supervision en direct, instance chaude et optimisations de la story 6 livrés ; critère de 800 req/s sous 200 ms **non tenu** sur la machine des mesures, voir [Résultat de la mesure](#résultat-de-la-mesure-story-6)) :

- jeu `contracts/fixtures/load-2000.json` : 2 000 hôpitaux factices (codes `load-0001` à `load-2000`, sans `hospitalId`), positions dans l'emprise `contracts/fixtures/bbox.json`, 5 à 50 lits, 3 à 8 spécialités du référentiel ; chaque spécialité du référentiel est offerte par au moins 20 hôpitaux (vérifié par le générateur, qui échoue sinon ; 25 au moins avec les 80 codes actuels du référentiel). Produit par `java tests/load/generate-load-fixtures.java` (depuis la racine du dépôt, sans dépendance), graine fixe `20261221` : relancer le générateur redonne le même fichier ;
- profil Compose `load` : `recommendation-service-load`, instance mesurée de la même image que `recommendation-service`, limitée à 2 CPU et 1 Go, sur le seul réseau `backend` (jamais servie par `edge`), et `jmeter` (JMeter 5.6.3 sur JRE 21, image `tests/load/Dockerfile`, archive vérifiée par sa somme SHA-512), après `keycloak-load-test-client`, service ponctuel qui ajoute le client `medhead-load-test` au realm (absent de toute pile démarrée sans ce profil). Kafka, PostgreSQL, Keycloak, OSRM et `hospital-registry` sont dans les profils `app` et `load` ; `edge` et `frontend` restent dans `app` seul ;
- plan `tests/load/recommendation.jmx` : jeton `medhead-load-test` demandé une fois au début, valable 30 min : `run.sh` refuse une montée + un palier de plus de 1 740 s (29 min), puis montée de 0 à 800 req/s en 2 min et palier de 5 min à 800 req/s. Chaque requête tire une spécialité du référentiel et une position dans l'emprise. Les réponses `degraded` (vol d'oiseau) et `not-requested` (réservation non accusée) ont leur propre libellé dans le rapport (`recommendation-degraded`, `recommendation-not-requested`, `recommendation-degraded-not-requested`) et ne comptent pas comme erreurs HTTP ;
- modèle de charge : cadence imposée sur des connexions réutilisées, comme derrière une passerelle. Un groupe de 300 fils (`--threads`) boucle sur la requête ; chaque fil garde sa connexion HTTP ouverte (keep-alive) d'une requête à l'autre. Un minuteur commun (JSR223 Groovy, JMeter de base sans greffon) leur distribue des arrivées de Poisson (aléatoires, au débit visé en moyenne) : montée linéaire de 0 au débit visé, puis palier, calendrier compté depuis le début du test, jeton demandé avant. La cadence ne dépend pas des temps de réponse tant qu'un fil est libre à chaque arrivée, c'est-à-dire tant que les fils dépassent débit × temps de réponse (240 fils occupés à 800 req/s et 300 ms) ; sinon les arrivées prennent du retard, le débit servi passe sous la cible et `run.sh` le signale, avec le nombre de fils occupés estimé. Le nombre de connexions ouvertes vers l'instance reste de l'ordre du nombre de fils : Tomcat ferme une connexion après 100 requêtes (`max-keep-alive-requests`, réglage par défaut inchangé) et le fil en rouvre alors une : c'est l'explication probable, non mesurée, des connexions en `TIME_WAIT` observées au tir de référence. Différence avec le modèle ouvert (`Open Model Thread Group`) des tirs jusqu'au 2026-12-30 : il créait un fil, donc une connexion TCP, par arrivée, la latence mesurée comprenait une ouverture de connexion par requête, et un service ralenti faisait s'accumuler les fils (jusqu'à ~15 900 sur cette machine) ; les chiffres des deux modèles ne se comparent donc pas directement ;
- `recommendation-service` expose `/actuator/prometheus` sur son port de gestion 8081 (jamais routé par `edge`, qui répond 404) : latence HTTP `http.server.requests` en histogramme, avec un seuil à 200 ms (bucket `le="0.2"`), et métriques métier préfixées `medhead_` avec l'étiquette `service`, sans coordonnée : `medhead_reservation_publish_failures_total` (demandes sans accusé dans les 50 ms), `medhead_routing_osrm_calls_seconds` (histogramme des appels `table` à OSRM, préchauffage compris, seuil au délai OSRM : bucket `le="0.08"`, étiquette `outcome` : `ok`, `timeout` pour un délai dépassé, `error` pour tout autre échec, `rejected` pour un appel refusé par le disjoncteur ouvert, compté avec une durée nulle puisqu'aucune requête n'est émise) et `medhead_recommendations_total` (recommandations servies, étiquettes `degraded` `true` / `false` et `reservation` `requested` / `not-requested` ; les refus 422 n'y sont pas comptés) ;
- profil Compose `observability` : Prometheus 3.13 (`prom/prometheus:v3.13.7`, configuration `infra/prometheus/prometheus.yml`) collecte toutes les 5 s la seule instance mesurée `recommendation-service-load` ; Grafana 13 (`grafana/grafana:13.4.1`) charge au démarrage la source Prometheus et le tableau de bord versionnés dans `infra/grafana/` (aucune action manuelle, tableau non modifiable depuis Grafana). Tous deux tournent dans leurs propres conteneurs, à part de l'instance mesurée, et `run.sh` les démarre avec le profil `load` ;
- instance chaude : avant de se déclarer prête, `recommendation-service` préchauffe OSRM sur toute l'emprise `contracts/fixtures/bbox.json` (grille de 6 × 6 zones, chaque centre appelé vers les centres des zones voisines, au délai réel de 80 ms, hors disjoncteur) et le chemin d'envoi Kafka (un message accusé sur `medhead.recommendation-service.warm-up.v1`, topic lu par personne et conservé 1 heure ; aucun message sur le topic des demandes). Dès la première requête après le démarrage, à faible débit, les distances sont donc routières partout dans l'emprise et les demandes de réservation accusées dans les 50 ms ; aucun délai n'est relevé pour y parvenir. Au début d'un tir par défaut, les 1 000 premières requêtes n'ont plus de réponse `degraded` depuis le client OSRM de la story 6 ; leurs `not-requested` dépassent encore 1 % sur certains tirs (1,6 et 1,8 % sur deux tirs sur cinq), machine saturée. Préchauffage nominal en 1 à 3 s après le démarrage de Spring (la première tentative OSRM échoue souvent sur une ou deux zones, le temps d'ouvrir la connexion : un avertissement, puis réussite à la deuxième), dans le `start_period` de 30 s de la sonde. « Non prête » (readiness `OUT_OF_SERVICE`, 503 sur `/actuator/health/readiness` du port 8081) veut dire : copie locale pas encore rattrapée, ou préchauffage pas encore réussi (indicateur `warmUp`). Tant qu'OSRM ou Kafka ne répond pas, le préchauffage est retenté toutes les 1,5 s, avec un avertissement sans coordonnées (« OSRM not warmed up » ou « Kafka not warmed up », avec le seul type d'exception) ; l'instance devient prête à leur retour, sans redémarrage. Une fois prête, elle ne préchauffe plus : une coupure ultérieure retombe sur le comportement dégradé habituel (`degraded: true`, `not-requested`).

Lancer un tir (`.env` rempli, voir [Démarrer la PoC](#démarrer-la-poc)) :

```bash
tests/load/run.sh                                   # montée 120 s, palier 300 s, 800 req/s, PostgreSQL et Kafka en tmpfs
tests/load/run.sh --ramp-up 60 --hold 600 --rate 800 --keep
tests/load/run.sh --disk                            # PostgreSQL et Kafka sur leurs volumes (disque de la machine)
tests/load/run.sh --threads 500                     # plus de fils, donc de connexions, si la cadence prend du retard
```

Stockage du tir : par défaut, PostgreSQL et Kafka du projet `medhead-load` écrivent en mémoire, dans des tmpfs de taille bornée (`tests/load/compose.tmpfs.yaml`, ajouté par `run.sh` au seul projet `medhead-load` : 3 Gio pour `/var/lib/postgresql`, 2 Gio pour `/var/lib/kafka/data`). Sur la machine des mesures, les synchronisations disque du WAL de PostgreSQL (plus de 20 s par `fsync`) ralentissaient le registre, Kafka et l'instance mesurée, au point de faire échouer le tir (39 à 66 % d'erreurs sur disque, 0,04 % en tmpfs). La mesure par défaut écarte donc le disque de la machine : elle ne mesure ni la durabilité des données (tout est perdu à la suppression du projet, ce qui ne change rien pour un tir qui repart toujours d'un projet vide), ni la tenue de PostgreSQL et Kafka sur un disque réel ; elle n'écarte pas la charge CPU de la machine. Avant toute construction ou démarrage, `run.sh` lit la mémoire disponible (`MemAvailable` de `/proc/meminfo`) et exige la taille des tmpfs + 3 Gio de marge pour les autres conteneurs, soit 8 Gio ; sinon il s'arrête sans rien démarrer, en donnant la mémoire requise et disponible et en suggérant d'arrêter la pile de démonstration (`docker compose -p medhead stop`) ou `--disk`. `MEDHEAD_LOAD_MEM_REQUIRED_GIB` (entier, en Gio) remplace ce seuil. `--disk` tire comme avant, sur les volumes nommés, sans contrôle de mémoire. Les volumes de la pile de démonstration ne changent pas. Un tmpfs plein met PostgreSQL ou Kafka en échec et rend le tir non conforme : son occupation en fin de tir est consignée dans `run.txt`. Avec `--keep`, les tmpfs occupent la mémoire jusqu'au `down -v`.

Le tir tourne dans un projet Compose à part, `medhead-load` (volumes et réseaux propres) : la pile de démonstration (projet `medhead`) n'est jamais touchée. Elle partage toutefois les processeurs de la machine : pour un tir dont les chiffres comptent, arrêter la pile de démonstration (`docker compose -p medhead stop`, puis `docker compose -p medhead start` après le tir) et les autres charges lourdes. `run.sh` vérifie que `MEDHEAD_KEYCLOAK_LOAD_TEST_SECRET` et `MEDHEAD_KEYCLOAK_ADMIN_PASSWORD` sont définis (sinon il s'arrête en nommant la variable, sans rien démarrer), construit les images avec l'étiquette `load` (celles de la démonstration ne sont pas réétiquetées), démarre le registre avec les jeux `scenario` et `load-2000` et la remise des lits active, attend que l'outbox soit relayée vers Kafka (3 min au plus, sinon échec sans tir), puis que l'instance mesurée soit prête, ajoute le client `medhead-load-test` (`keycloak-load-test-client`, voir [Recommandation d'hôpital](#recommandation-dhôpital)), joue le plan et produit le rapport. En fin de tir, réussi ou non, le projet est supprimé (`down -v`) ; `--keep` le laisse démarré pour inspection (`docker compose -p medhead-load --profile load --profile observability down -v` ensuite). Un jeton refusé (par Keycloak, ou 401/403 de l'instance) arrête le tir sans rapport.

Lire le rapport : `tests/load/results/<horodatage>/report/index.html` (dossier ignoré par git), avec le résultat brut (`results.jtl`, CSV sans corps de réponse), le journal de JMeter et `run.txt` (commit, arguments, stockage `tmpfs` ou `disque`, limites de l'instance mesurée `cpus` et `mem_limit` lues sur son conteneur, processeurs, mémoire totale et disponible au départ, conteneurs en cours d'exécution pendant le tir et, en tmpfs, occupation des deux tmpfs en fin de tir, réussie ou non). Le rapport ne couvre que le palier (montée et demande de jeton écartées) : p95 et p99 (colonnes « 95th pct » et « 99th pct » du tableau Statistics), débit, taux d'erreur, et le nombre de réponses de chaque libellé. La ligne Total compte aussi les réponses `degraded` et `not-requested` ; la ligne `recommendation` ne compte que les réponses nominales, dont `run.sh` affiche aussi p95 et p99. Un tir valide n'a aucune réponse `degraded`. `run.sh` affiche d'abord le début du tir, à part du palier : parmi les 1 000 premières requêtes de recommandation (par heure de départ, montée comprise, jeton écarté), le nombre et la part de réponses `degraded` et `not-requested`, d'après les libellés JMeter ; un tir plus court le dit et donne le nombre réellement compté. Ces requêtes partent au tout début de la montée, à faible débit : elles montrent l'instance chaude ou froide (critère R3), pas sa tenue au palier. Il résume ensuite le palier et dit si le critère est tenu : débit visé atteint (à 5 % près), palier complet (au moins 90 % des requêtes attendues), p99 < 200 ms, moins de 1 % d'erreurs, aucune réponse `degraded`, moins de 1 % de `not-requested`, et instance mesurée ni tuée (mémoire) ni redémarrée pendant le tir (elle n'est jamais redémarrée automatiquement). Si JMeter ne s'arrête pas dans les 3 min qui suivent la fin du palier (service bloqué, requêtes en cours), `run.sh` l'arrête et produit le rapport des résultats partiels. Le rapport est produit même quand le critère n'est pas tenu. Ni le secret ni le jeton ne sont écrits dans les résultats ; `run.sh` le vérifie et supprime le dossier sinon.

Suivre le tir en direct : `run.sh` affiche l'adresse du tableau de bord dès que Grafana est prêt, avant le démarrage de l'instance mesurée : <http://127.0.0.1:3000/d/medhead-tenue-en-charge> (port `MEDHEAD_GRAFANA_PORT` de `.env`, 3000 par défaut), ouverte sans connexion. Le tableau se rafraîchit toutes les 5 s ; une fois le projet supprimé, il n'existe plus : pour le relire après le tir, lancer avec `--keep`. Grafana n'est publié que sur `127.0.0.1`, jamais sur le réseau de la machine ; le visiteur y est un lecteur anonyme, sans formulaire de connexion ni authentification basique, donc sans accès d'administration. Prometheus n'est pas publié sur l'hôte. Le profil `app` seul ne publie toujours que `edge`.

Lire les panneaux (requêtes sur `/api/v1/recommendations`, fenêtre glissante de 30 s) :

- « Latence p95 et p99 » : quantiles calculés par Prometheus depuis l'histogramme, face à la ligne de 200 ms. Leur précision dépend des buckets de l'histogramme : le bucket de 200 ms rend la comparaison au seuil exacte, la valeur affichée entre deux buckets est interpolée. Le rapport JMeter, mesuré côté client (réseau et file d'attente de Tomcat compris), fait foi pour le critère ;
- « Débit » : requêtes par seconde reçues, toutes réponses confondues, face à la ligne de 800 req/s ;
- « Erreurs serveur (5xx) » : part des réponses 5xx, face à la ligne de 1 % ; « Erreurs client (4xx) » est affiché à part. Les réponses `degraded` et `not-requested` sont des réponses 200 : elles ont leur propre panneau ;
- « Latence des appels à OSRM p95 et p99 » : quantiles de `medhead_routing_osrm_calls_seconds` (appels refusés par le disjoncteur exclus), face à la ligne du délai de 80 ms ; un p99 au-delà de 80 ms veut dire que des appels dépassent le délai (ils sont comptés avec leur durée réelle, qui peut atteindre plusieurs fois le délai) et passent au vol d'oiseau. Répartition par issue : `sum by (outcome) (rate(medhead_routing_osrm_calls_seconds_count[30s]))` dans Prometheus ;
- « Part des réponses degraded et not-requested » : parts calculées côté serveur depuis `medhead_recommendations_total`, face à la ligne de 1 % ; elles concordent avec les libellés du rapport JMeter, qui fait foi pour le critère.

Une instance mesurée arrêtée apparaît comme cible `down` dans Prometheus, qui reste sain (panneaux vides). Seul `recommendation-service` est supervisé : c'est le service mesuré par le tir ; `hospital-registry` garde `health` et `metrics` sans export Prometheus, et la supervision de tous les services, les alertes et les journaux reviennent à la fondation production-ready.

Machine des mesures : poste de développement à 4 CPU et 15 Go de mémoire, partagés par JMeter, Kafka, PostgreSQL, Keycloak, OSRM, `hospital-registry`, Prometheus, Grafana et l'instance mesurée (seule limitée) ; les chiffres en dépendent. Le tir n'est jamais joué en CI.

#### Résultat de la mesure (story 6)

Rapport versionné du dernier tir : `tests/load/rapport-final/` (`statistics.json` du palier par libellé, `run.txt` pour la configuration, `synthese.md` pour les deux tirs finaux, l'outbox, le goulot et les limites). Réglages de l'instance issus de la story 6 : client OSRM à délai unique de 80 ms sur tout l'appel (connexion, en-têtes et corps, au lieu de délais qui s'additionnaient), HTTP/1.1 explicite, connexions réutilisées et 32 appels simultanés au plus ; tas de la JVM à 50 % de la mémoire du conteneur (`-XX:MaxRAMPercentage=50`, ~735 Mio occupés sur 1 024 en tir au lieu de ~970) ; producteur Kafka à `linger.ms` 5 (délai d'accusé de 50 ms inchangé). Disjoncteur, cinq candidats, délai OSRM de 80 ms et données OSRM en MLD inchangés.

Deux tirs finaux par défaut (tmpfs, démo arrêtée, 300 fils, instance à 2 CPU et 1 Go), le 2027-01-02 :

| Palier de 300 s à 800 req/s | Tir 1 | Tir 2 |
|---|---|---|
| Débit servi, erreurs HTTP | 802,2 req/s, 0 % | 799,9 req/s, 0 % |
| p95 / p99 | 184 / 385 ms | 324 / 457 ms |
| `degraded` | 94,39 % | 95,29 % |
| `not-requested` | 6,18 % | 5,71 % |
| 1 000 premières requêtes (`degraded` / `not-requested`) | 0 / 1,8 % | 0 / 0,1 % |
| Retard max du groupe `hospital-registry` ; outbox non relayée max | 1 301 ; 600 (0 moins de 15 s après la fin) | 1 194 ; 714 (idem) |

Le critère n'est pas tenu : la cadence de 800 req/s l'est, sans erreur, mais l'instance y passe au vol d'oiseau (`degraded`) pour 94 à 95 % des réponses. Débit le plus haut tenu dans le critère : 200 req/s (tir court, p99 23 ms, aucune `degraded`) ; à 300 et 400 req/s, p99, erreurs et `not-requested` tiennent mais une et six réponses `degraded` suffisent à le manquer ; à 600 req/s, la moitié des réponses sont `degraded`.

Goulot : le CPU de la machine des mesures, pas OSRM ni le code de l'instance. Au palier, les conteneurs occupent ~3,3 à 3,6 CPU sur 4, la pression CPU de la machine est de ~70 % et celle de l'instance de ~50 % : l'instance n'obtient que ~1,1 CPU sur ses 2 (limite, pas réservation) et ses fils attendent un CPU la moitié du temps. OSRM répond en 4 ms au p50 et moins de 20 ms au p99 pendant le palier, mais l'instance voit ses appels réussis à ~50 ms de médiane et ses délais se déclencher vers 120 à 150 ms pour une échéance de 80 ms ; le disjoncteur s'ouvre alors une soixantaine de fois par tir. Même cause pour l'accusé Kafka au-delà de 50 ms (`not-requested`). MLD reste (CH non justifié par la mesure). Limites : 4 CPU partagés par tout le tir, disque SATA écarté par les tmpfs (rien n'est mesuré sur disque), variabilité d'un tir à l'autre (p99 de 190 à 457 ms sur le même code). La suite (machine plus puissante, JMeter et supervision sur une autre machine, ou CPU réservés à l'instance) revient à l'utilisateur.

### Documentation et reporting

À compléter : readme final et dépôt d'architecture avec le reporting.
