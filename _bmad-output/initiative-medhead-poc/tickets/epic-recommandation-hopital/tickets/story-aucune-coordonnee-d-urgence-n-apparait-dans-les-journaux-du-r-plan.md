---
title: "Aucune coordonnée d'urgence n'apparaît dans les journaux du routage"
type: fix
ticket: '10'
created: '2026-12-14'
status: built
baseline_revision: '497c007ead96cdfb1376a60ae041bdcfb70c560c'
route: full
route_source: auto
risk: medium
review: quick
review_source: pinned
lenses_ran: [quick]
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/initiative-medhead-poc/tickets/epic-recommandation-hopital/epic-recommandation-hopital-retrospective.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** `osrm-routed` journalise chaque requête au niveau INFO, chemin compris : les coordonnées des urgences se retrouvent dans les journaux de `routing-service` (rétrospective, F5), contraire à R7. Deux défauts voisins : le dépannage PostgreSQL du readme fait supprimer la base sans Kafka, ce qui fige la copie locale (F7) ; le job Tests Java échoue quand Maven Central refuse le téléchargement de Maven (PR #23, exécution 49311981233).

**Approach:** Image OSRM lancée en `--verbosity WARNING`, publiée sous `2026-12-14.1` (le push qui modifie `infra/osrm/` déclenche la publication d'une étiquette absente) et reportée partout ; test d'intégration qui lit les journaux du conteneur OSRM après une recommandation par la route ; readme corrigé ; dans le job Tests Java, téléchargement de Maven réessayé puis repris sur le miroir Google de Maven Central.

## Boundaries & Constraints

**Always:** AD-8, AD-14, AD-15, R7. Propres à cette story :
- étiquette `2026-12-14.1` (décision du 2026-12-14) ; `2026-01-01` reste publiée, jamais réécrite ;
- la date de l'extrait (2026-01-01) reste nommée dans la description de l'image, séparée de l'étiquette ;
- miroir Maven : `https://maven-central.storage-download.googleapis.com/maven2` par `MVNW_REPOURL` ; la somme sha256 épinglée dans `.mvn/wrapper/maven-wrapper.properties` reste vérifiée par le wrapper.

**Ask First:** si `2026-12-14.1` n'est pas publiée automatiquement par le push (lancement manuel du workflow « Données OSRM » par l'utilisateur, hitl).

**Never:** autre changement de l'extrait, d'OSRM ou de ses options ; nouvel extrait ; journalisation désactivée au-delà de `WARNING` (les erreurs d'OSRM restent visibles) ; changement des builds Docker Java.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Recommandation par la route | OSRM `2026-12-14.1` | `degraded: false` ; aucune ligne `/table/v1/` ni coordonnée dans les journaux du conteneur | — |
| Sonde de santé | Compose, toutes les 10 s | conteneur `healthy`, sonde absente des journaux | — |
| Maven Central refuse (429) | cache du wrapper absent | Maven pris sur le miroir, somme vérifiée, build poursuivi | les deux sources en échec : job en échec |

</frozen-after-approval>

## Code Map

- `infra/osrm/Dockerfile` -- `ARG OSRM_DATA_TAG` (étiquette, lue par `osrm-data.yml`) utilisé aussi pour la date de l'extrait dans la description : séparer ; `ENTRYPOINT` sans `--verbosity` (`osrm-routed --help` : `-l [ --verbosity ] arg (=INFO)`).
- `.github/workflows/osrm-data.yml` -- publie à tout push touchant `infra/osrm/` si l'étiquette est absente de GHCR : pas de changement attendu.
- `compose.yaml` (`routing-service.image`), `services/recommendation-service/src/test/.../support/Containers.java` (`OSRM_IMAGE`), `readme.md` (section OSRM, dépannage l. 197) -- étiquette et volume Kafka.
- `src/test/.../adapters/out/routing/` -- tests OSRM réels via `IntegrationTest` (conteneur partagé) ; `ResilienceTest` (conteneur dédié) : modèle pour lire `getLogs()`.
- `.github/workflows/ci.yml` (job `java-tests`) -- cache `~/.m2/wrapper` ; `mvnw` honore `MVNW_REPOURL` et vérifie `distributionSha256Sum`.

## Tasks & Acceptance

**Execution:**
- [x] `infra/osrm/Dockerfile` -- `--verbosity WARNING`, `OSRM_DATA_TAG=2026-12-14.1`, `ARG OSRM_EXTRACT_DATE=2026-01-01` pour la description, commentaire d'en-tête à jour.
- [x] `compose.yaml`, `Containers.java`, `readme.md` -- étiquette `2026-12-14.1` ; readme : dépannage qui supprime aussi `medhead_kafka-data`, avec la raison.
- [x] Test d'intégration -- recommandation par la route (`degraded: false`), puis journaux du conteneur OSRM sans `/table/v1/` ni les coordonnées envoyées.
- [x] `.github/workflows/ci.yml` -- étape avant le build, si le cache du wrapper manque : `./mvnw -v` réessayé, puis avec `MVNW_REPOURL` sur le miroir.
- [x] Construction locale de l'image `2026-12-14.1` (`docker build infra/osrm`) pour les tests et la PoC avant publication.

**Acceptance Criteria:**
- Given la PoC sur `2026-12-14.1`, when plusieurs recommandations passent par la route, then `degraded: false` et `docker compose logs routing-service` ne contient ni `/table/v1/` ni coordonnée.
- Given la CI, when Tests Java tourne, then le nouveau test prouve l'absence de ces lignes ; and the job réussit sur une exécution de push de branche neuve.
- Given GHCR, when la branche est poussée, then `ghcr.io/antoinelabard/medhead-osrm-data:2026-12-14.1` existe et `2026-01-01` est inchangée.

## Implementation Notes

- Implémenté directement dans la session (sans sous-agent de code).
- `infra/osrm/Dockerfile` : `--verbosity WARNING`, `OSRM_DATA_TAG=2026-12-14.1`, nouvel `ARG OSRM_EXTRACT_DATE=2026-01-01` pour la description de l'image ; en-tête : toute modification de l'image impose une nouvelle étiquette. Image construite en local : description « extrait … du 2026-01-01 », version `2026-12-14.1`.
- Étiquette reportée dans `compose.yaml` et `support/Containers.java` ; readme : étiquette, niveau de journal et procédure de changement d'image (la mention `IntegrationTest`, périmée depuis la story 2.7, remplacée par `support/Containers.java`) ; dépannage PostgreSQL : supprimer aussi `medhead_kafka-data`, avec la raison.
- `OsrmContainerTest.osrmDoesNotLogRequestCoordinates` : appel par la route au conteneur partagé, puis `getLogs()` sans `/table/v1/` ni les coordonnées envoyées. Vérifié qu'il échoue sur l'image `2026-01-01` et passe sur `2026-12-14.1`.
- CI, job Tests Java : étape « Téléchargement de Maven » si le cache du wrapper manque : 3 essais sur Maven Central, puis 3 sur le miroir Google, par `MVNW_REPOURL`. Surprise : le wrapper range Maven dans un dossier nommé d'après un hachage de l'URL ; une copie prise sur le miroir est renommée sous le nom attendu pour Maven Central (fonction `hash_string` de `mvnw`), pour que le build et le cache la retrouvent. Simulé en local avec un Maven Central introuvable et un dossier personnel vierge : repli sur le miroir, dossier `56ba1f9f` (nom Maven Central), Maven retrouvé sans téléchargement.
- Incident : disque plein pendant la construction de l'image OSRM ; cache de construction Docker vidé avec l'accord de l'utilisateur (environ 11 Go).
- Vérifié : `./mvnw -B verify` vert (170 tests) ; `actionlint` sans erreur ; PoC sur `2026-12-14.1` : `routing-service` sain, recommandations `degraded: false`, aucune ligne `table/v1` ni coordonnée dans ses journaux.
- Publication (hitl) : faite par le workflow « Données OSRM » au push de la branche, l'étiquette étant absente de GHCR ; à confirmer sur la PR.

## Verification

**Commands:**
- `docker build infra/osrm -t ghcr.io/antoinelabard/medhead-osrm-data:2026-12-14.1` -- expected: image construite
- `./mvnw -B verify` -- expected: BUILD SUCCESS, nouveau test vert
- `docker run --rm -v "$PWD":/repo -w /repo rhysd/actionlint:1.7.12` -- expected: aucun problème
- PoC : recommandations via edge puis `docker compose logs routing-service | grep -c table/v1` -- expected: 0
- PR : `gh pr checks` -- expected: tous verts (Tests Java relancé seulement si l'image n'était pas encore publiée au moment du premier run)

## Review Triage Log

**Passe 1 (lens quick)** — medium 1, low 3, sans changement 1.

- medium, patch — une copie de Maven prise sur le miroir restait sous le nom de dossier du miroir : avec la version précédente (étape à chaque exécution, source passée par `GITHUB_ENV`), un cache rempli par un repli renvoyait chaque exécution suivante vers Maven Central (3 essais en échec sous 429). La copie est désormais renommée sous le nom attendu pour Maven Central ; étape de nouveau limitée au cache absent, comme prévu ; resimulée.
- low, patch — le test ne vérifiait que les coordonnées de l'urgence : celles de l'hôpital candidat aussi. Il appelle l'adaptateur plutôt qu'une recommandation complète : réponse par la route équivalente à `degraded: false` au niveau d'OSRM, conservé.
- low, patch — deux commentaires de `osrm-data.yml` (étiquette = date de l'extrait ; seul un changement d'extrait impose une étiquette) devenus faux : corrigés.
- low, patch — note hitl du ticket contraire à la publication automatique au push : reformulée (lancement manuel seulement si la publication n'a pas lieu ; relance de Tests Java possible au premier push).
- sans changement — critère GHCR et course entre la CI et la publication de l'image : vérifiés sur la PR, relance de Tests Java prévue par la Verification.

Vérification après patchs : `actionlint` sans erreur ; `OsrmContainerTest` vert (2 tests).
