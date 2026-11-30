---
title: 'main et develop n''acceptent que des PR à CI verte'
type: chore
ticket: '6'
created: '2026-11-30'
status: built
baseline_revision: 'b3f5fad730ba0fd72209430b106f1e8c63652c65'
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

**Problem:** `main` et `develop` ne sont pas protégées : un push direct ou une PR à CI rouge peut y entrer, ce qui casse le workflow Gitflow et rend le pipeline de la story 1.2 facultatif.

**Approach:** Un ruleset GitHub versionné dans le dépôt cible `main` et `develop` : PR obligatoire, checks du workflow `CI` requis (`Tests Java`, `Tests Angular`, `Image frontend`, `Image recommendation-service` — les checks de tests sont requis directement, car un job d'image sauté compte comme réussi), push forcé et suppression interdits, aucun contournement. Un script `gh` idempotent le crée ou le met à jour ; l'utilisateur l'applique (hitl), l'agent vérifie ensuite qu'un push direct sur `develop` est refusé et qu'une PR à CI rouge est bloquée.

</frozen-after-approval>

## Implementation Notes

Voie oneshot : un fichier JSON et un script d'une trentaine de lignes, sans code applicatif. Le script n'est pas exécuté par l'agent (hitl : l'utilisateur applique les protections).

- Fichiers : `.github/rulesets/gitflow.json` (ruleset), `.github/rulesets/apply.sh` (création ou mise à jour idempotente par nom via `gh api`), `readme.md` (un paragraphe).
- `integration_id: 15368` (app GitHub Actions, vérifié par `gh api apps/github-actions`) : seuls les checks émis par Actions satisfont la règle.
- `required_approving_review_count: 0` : projet mené seul, une approbation obligatoire empêcherait toute fusion. `strict_required_status_checks_policy: false` : pas d'obligation de rebaser sur la base avant fusion.
- Appliqué par l'utilisateur le 2026-11-30 : ruleset `gitflow-main-develop` #28402113, règles actives sur `develop` : `deletion`, `non_fast_forward`, `pull_request`, `required_status_checks`.
- Vérifié : push direct d'un commit sur `develop` refusé (GH013 : « Changes must be made through a pull request », « 4 of 4 required status checks are expected ») ; PR jetable #6 avec un test Vitest cassé : `mergeStateStatus=BLOCKED` (Tests Angular rouge, images sautées) ; PR fermée, branche supprimée.
- Hors périmètre : `frontend/angular.json` modifié localement par Angular CLI (`"analytics": false`, réponse de l'utilisateur à l'invite), laissé hors du commit.

## Verification

**Commands:**
- `bash -n .github/rulesets/apply.sh && jq . .github/rulesets/gitflow.json` -- expected: syntaxe valide
- après application par l'utilisateur : `gh api repos/{owner}/{repo}/rules/branches/develop` -- expected: règles `pull_request`, `required_status_checks` (4 checks), `non_fast_forward`, `deletion`
- `git push origin HEAD:develop` d'un commit vide -- expected: refusé par le ruleset
- PR jetable avec un test cassé, `gh pr view --json mergeStateStatus` -- expected: `BLOCKED` ; PR et branche supprimées ensuite

## Review Triage Log

- low — `apply.sh` : recherche du ruleset sans pagination (> 30 rulesets) ; correction directe, `--paginate` ajouté. patch.
- false — `apply.sh` : ruleset d'organisation homonyme ; `antoinelabard/medhead` est un dépôt personnel, aucun ruleset hérité possible. rejeté.
- low — `apply.sh` : `jq` requis mais absent des prérequis ; ajouté à l'en-tête. patch.
- low — `readme.md` : « aucun contournement » absent du paragraphe ; ajouté (administrateurs compris). patch.
