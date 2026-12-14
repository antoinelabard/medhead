---
title: 'Les builds Maven résistent aux refus de Maven Central'
type: chore
ticket: '1'
created: '2026-12-14'
status: built
baseline_revision: '972e3a69b29326017652beeddfcfba224304edfc'
route: oneshot
route_source: auto
risk: low
review: quick
review_source: pinned
lenses_ran: [quick]
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/backlog/story-les-builds-maven-resistent-aux-refus-de-maven-central.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Maven Central refuse par moments des dépendances (429) aux runners GitHub : tests Java et builds Docker Java échouent sur `spring-boot-starter-parent` et imposent des relances (PR #23, #24, #25, #27).

**Approach:** Paramètres Maven versionnés `.mvn/settings.xml`, chargés partout par `.mvn/maven.config` (`--global-settings`, pour ne pas écraser les paramètres personnels) : profil actif qui déclare `central` puis `google-maven-central` (`https://maven-central.storage-download.googleapis.com/maven2`), en dépôts et en dépôts de plugins, sommes de contrôle en mode strict ; aucun réessai HTTP sur `central` (`aether.connector.http.retryHandler.count.central=0`), pour que Maven passe aussitôt au miroir au lieu d'attendre chaque refus.

Constaté avant le plan, Maven Central simulé par un serveur local qui répond 429 à tout : `validate` réussit, chaque fichier pris sur le miroir, en 37 s ; avec les réessais par défaut, plus de 5 minutes (4 refus attendus par fichier).

</frozen-after-approval>

## Implementation Notes

- `.mvn/settings.xml` : profil actif, `central` puis `google-maven-central` en dépôts et dépôts de plugins, `checksumPolicy` `fail`, snapshots désactivés ; reprend le bloqueur des dépôts `http://` du `conf/settings.xml` de Maven, que `--global-settings` remplace.
- `.mvn/maven.config` : `--global-settings=${maven.multiModuleProjectDirectory}/.mvn/settings.xml` (chargé aussi depuis un sous-module) et `-Daether.connector.http.retryHandler.count.central=0`.
- Dockerfiles Java : `.mvn/wrapper/` copié avant la couche du wrapper, le reste de `.mvn/` juste avant les POM.
- Readme (installation) et `deferred-work.md` (entrée traitée, et entrée ouverte : téléchargement de Maven sans repli dans les builds Docker).
- Simulation sur une copie du dépôt, Maven Central remplacé par un serveur local à 429, dépôt local vide : `package` réussit en 119 s, 964 téléchargements depuis le miroir, 0 depuis Maven Central. Les deux sources en échec : build en échec, `spring-boot-starter-parent:pom:4.1.3` nommé.
- `./mvnw -B verify` vert (171 tests) ; images `hospital-registry` et `recommendation-service` construites avant et après le réordonnancement ; actionlint sans problème.

## Verification

**Commands:**
- Simulation : Maven Central remplacé par un serveur local à 429, dépôt local vide, `./mvnw -B validate` -- expected: BUILD SUCCESS, téléchargements depuis `google-maven-central`
- `./mvnw -B verify` -- expected: BUILD SUCCESS, 171 tests
- `docker compose --profile app build hospital-registry recommendation-service` -- expected: images construites
- `docker run --rm -v "$PWD":/repo -w /repo rhysd/actionlint:1.7.12` -- expected: aucun problème
- PR : `gh pr checks` -- expected: tous verts

## Review Triage Log

**Passe 1 (lens quick)** — medium 1, low 2.

- medium, patch — `--global-settings` remplace le `conf/settings.xml` de Maven et retirait le bloqueur `maven-default-http-blocker` (CVE-2021-26291) : bloqueur recopié dans `.mvn/settings.xml`, commentaire corrigé ; vérifié par `help:effective-settings`.
- low, patch — `COPY .mvn/` avant la couche du wrapper dans les Dockerfiles : toute retouche des paramètres retéléchargeait Maven. `.mvn/wrapper/` seul avant cette couche, le reste avant les POM ; images reconstruites.
- low, patch — `deferred-work.md` laissait croire les builds Docker à l'abri des 429 : la distribution Maven y reste téléchargée depuis Maven Central seul (hors périmètre, Boundaries) ; précisé et ouvert en travail différé.

Vérification après patchs : `./mvnw -B -DskipTests package` vert, images construites, actionlint sans problème.
