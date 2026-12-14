---
title: 'Refactor sweep'
type: refactor
ticket: '8'
created: '2026-12-14'
status: built
baseline_revision: 'a638b568bcd47d761c58860471d8bae7387749a7'
route: oneshot
route_source: auto
risk: low
review: quick
review_source: pinned
lenses_ran: [quick]
review_loop_iteration: 0
context: []
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Les stories 2.1 à 2.9 ont laissé des éléments différés, dont deux variantes d'un même défaut qui ont fait échouer la CI de la PR #21 (erreurs 429 de Maven Central) ; l'epic ne peut se clore sans les traiter ou les reporter explicitement.

**Approach:** Nettoyage seul, sans comportement nouveau :
1. Dockerfile des deux services Java : la distribution Maven du wrapper est téléchargée dans sa propre couche, avant les POM, hors du cache de montage `/root/.m2` (`MAVEN_USER_HOME`), avec réessais espacés ; `dependency:go-offline` est lui aussi réessayé. Une modification de POM ne retélécharge plus Maven.
2. Job `Tests Angular` : si le cache du jar du générateur OpenAPI est absent (exécution de push sur une branche neuve, qui ne voit pas le cache de `develop`), le jar est téléchargé par `curl` avec réessais avant `npm ci`, à la version lue dans `frontend/openapitools.json`.
3. `KafkaBedReservationPublisher` : le préchauffage s'arrête sur une interruption au lieu de boucler sans pause (même correctif qu'`OsrmWarmUp`, relevé en revue de la story 2.7).
4. `HospitalPublicationTest` lit les topics par `support/TopicRecords` (ajouté en story 2.6) au lieu de sa copie locale.
5. readme : section de l'epic « Recommandation d'hôpital » marquée livrée.
6. `deferred-work.md`, section « Traités » : scission de la story 2.1 (devenue la story 9, livrée) ; 429 des builds Docker ; 429 du job Angular (nouvelle entrée, puis traitée) ; premier envoi Kafka de la story 2.5 remplacé par l'entrée de la story 2.7.

Reportés explicitement : premier envoi Kafka à froid et client Keycloak `medhead-load-test` (epic tenue en charge) ; attente des versions dans l'étape Cucumber, sans effet tant que la suite de `recommendation-service` ne tourne pas avec le registre (parcours E2E de l'epic page de recherche, AD-17).

</frozen-after-approval>

## Implementation Notes

Voie oneshot : deux Dockerfile, une étape de CI, quatre petites retouches de code, de test et de documentation.

- Dockerfile : `ENV MAVEN_USER_HOME=/opt/maven-user-home` (le wrapper y range la distribution ; le dépôt local reste `/root/.m2`, cache de montage), `COPY .mvn/ mvnw` puis `./mvnw -q -v` avec 5 essais espacés de 15 à 75 s, avant `COPY pom.xml` ; `dependency:go-offline` avec 3 essais. Vérifié : POM racine modifié → étape du wrapper `CACHED`, étapes suivantes reconstruites.
- CI : `id` sur l'étape de cache, étape `curl --retry 6 --retry-all-errors --retry-delay 20` si `cache-hit != 'true'` ; commande testée en local (jar 7.27.0 complet). `actionlint` sans erreur.
- `KafkaBedReservationPublisher.pause()` : arrêt du préchauffage sur interruption.
- `HospitalPublicationTest.scenarioRecords` délègue à `TopicRecords.all` (même tri par horodatage).
- `deferred-work.md` : nouvelle entrée « 429 du job Angular » et sept lignes dans « Traités » (trois traitées, une remplacée, trois reportées explicitement).
- Vérifié : `./mvnw -B verify` vert (169 tests) ; images des deux services construites.

## Verification

**Commands:**
- `docker run --rm -v "$PWD":/repo -w /repo rhysd/actionlint:1.7.12` -- expected: aucun problème
- `docker compose --profile app build hospital-registry recommendation-service` -- expected: images construites
- `./mvnw -B verify` -- expected: BUILD SUCCESS
- PR de la story : `gh pr checks` -- expected: tous les checks verts, exécution de push comprise

## Review Triage Log

**Passe 1 (lens quick)** — low 5 : 4 corrigés, 1 corrigé en partie.

- low, patch — `resolved_by` de la scission de la story 2.1 pointait vers ce plan : désormais vers le plan de la story 9, avec « constaté dans » ce plan, comme les autres lignes.
- low, patch — premier envoi Kafka à froid (entrée de la story 2.7) sans ligne « Traités » alors que l'Intent le reporte : ligne de report explicite ajoutée.
- low, patch — nouvelle entrée « 429 du job Angular » placée sous « ## Traités » : déplacée au-dessus. Les entrées ouvertes des stories 2.x, déjà sous ce titre avant ce changement, ne sont pas déplacées (règle : entrées existantes non modifiées).
- low, patch — boucles de réessai qui dormaient après le dernier essai : plus d'attente après le dernier échec.
- low, patch partiel — la couche du wrapper n'évite le téléchargement que si le cache de couches `type=gha` est disponible : comportement attendu, ligne de résolution précisée (sans cache, seuls les réessais protègent).

Vérification après patchs : images des deux services construites.

**Après la CI de la PR #22** — l'exécution de push a reçu 429 de Maven Central à chacun des 7 essais sur 2 minutes : les réessais seuls ne suffisent pas pour le jar du générateur. Ajout d'un repli sur le miroir officiel de Maven Central chez Google (`maven-central.storage-download.googleapis.com`), après 3 essais sur Maven Central, avec contrôle de la somme SHA-1 publiée ; même jar (SHA-1 `1c5eb64c…`) vérifié en local, repli testé en rendant Maven Central introuvable. Reste conforme à l'Intent (téléchargement par `curl` avec réessais).
