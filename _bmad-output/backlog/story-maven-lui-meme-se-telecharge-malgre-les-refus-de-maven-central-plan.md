---
title: 'Maven lui-même se télécharge malgré les refus de Maven Central'
type: chore
ticket: '2'
created: '2026-12-14'
status: built
baseline_revision: '57f156c59c7edbab1563b27932b222bec7838bb6'
route: oneshot
route_source: auto
risk: low
review: quick
review_source: pinned
lenses_ran: [quick]
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/backlog/story-maven-lui-meme-se-telecharge-malgre-les-refus-de-maven-central.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Dans les builds Docker Java, la distribution Maven du wrapper vient de Maven Central seul (5 essais) : 4 refus 429 ont fait échouer l'image hospital-registry sur la PR #28. Le repli sur le miroir Google n'existe que dans une boucle propre au job Tests Java.

**Approach:** Extraire l'étape « Téléchargement de Maven » de `ci.yml` dans `.mvn/wrapper/download-maven.sh` (Maven Central puis le miroir, 3 essais chacun ; copie du miroir renommée sous le dossier haché que `./mvnw` attend pour Maven Central, via `hash_string` de `mvnw` ; dossier pris dans `MAVEN_USER_HOME`, défaut `~/.m2`). Le job Tests Java et la couche wrapper des deux Dockerfiles l'appellent ; le script est dans `.mvn/wrapper/`, déjà copié avant cette couche.

</frozen-after-approval>

## Implementation Notes

- `.mvn/wrapper/download-maven.sh` (POSIX, dash) : boucle de l'ancienne étape de `ci.yml`, dossier pris dans `MAVEN_USER_HOME` (défaut `~/.m2`, comme `mvnw`), message d'erreur quand les deux sources échouent ; renommage refusé si `hash_string` n'est pas trouvée dans `mvnw`.
- `ci.yml` (job Tests Java, étape « Téléchargement de Maven ») et les deux Dockerfiles Java (couche wrapper) appellent le script ; ordre des couches inchangé (le script est dans `.mvn/wrapper/`).
- `deferred-work.md` : entrée « distribution Maven dans les builds Docker » traitée.
- Simulation, copie du dépôt avec `distributionUrl` vers un serveur local à 429, `MAVEN_USER_HOME` vide : succès en 23 s via le miroir, dossier renommé au hachage de Maven Central, `./mvnw -v` suivant sans requête ; deux sources en échec : code 1.
- Images `hospital-registry` et `recommendation-service` reconstruites sans cache ; shellcheck 0.11.0 et actionlint sans problème.

## Verification

**Commands:**
- Simulation : `MAVEN_USER_HOME` vide, Maven Central remplacé par un serveur local à 429 (copie du dépôt, `distributionUrl` réécrite), script lancé -- expected: succès, Maven pris sur le miroir, puis `./mvnw -v` sans téléchargement
- Les deux sources en échec -- expected: le script échoue
- `docker compose --profile app build --no-cache hospital-registry recommendation-service` -- expected: images construites
- `actionlint` et `shellcheck` -- expected: aucun problème
- PR : `gh pr checks` -- expected: tous verts

## Review Triage Log

**Passe 1 (lens quick)** — medium 1, faux 1.

- medium, patch — `hash_string` absente (mvnw modifié) : hachages vides, `rm -rf` sur tout le dossier des distributions. `rm -rf` supprimé (inutile : un dossier cible présent aurait fait réussir le premier essai), hachages vérifiés non vides avant `mv`. Vérifié avec un `mvnw` dont la fonction n'est plus reconnue : code 1, message explicite, copie du miroir conservée.
- faux — script seulement « intent-to-add » dans l'index : indexé au commit.

Vérification après patch : simulation à 429 rejouée (succès via le miroir, `./mvnw` suivant sans requête), shellcheck sans problème.
