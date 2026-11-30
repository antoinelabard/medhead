- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-socle-plateforme/tickets/story-chaque-push-et-pr-declenche-un-pipeline-qui-teste-builde-et-plan.md`
  summary: Pour la story 1.6, exiger les checks `Tests Java` et `Tests Angular` (ou un job agrégé) plutôt que les jobs d'images de la matrice.
  evidence: Quand les tests échouent, le job `images` est sauté sous le nom littéral `Image ${{ matrix.service }}` (exécution 46402408520) et GitHub compte un job sauté comme réussi pour les checks requis : exiger seulement `Image frontend` / `Image recommendation-service` ne bloquerait pas une PR aux tests rouges.
- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-socle-plateforme/tickets/story-kafka-demarre-avec-ses-cinq-topics-declares-plan.md`
  summary: Épingler la version du frontend BuildKit (`# syntax=docker/dockerfile:1` → version exacte) dans tous les Dockerfile.
  evidence: `docker/dockerfile:1` est une étiquette mouvante, contraire à « versions exactes épinglées » ; motif présent dans les quatre Dockerfile depuis la story 1.1 (relevé en revue de la story 1.4).
