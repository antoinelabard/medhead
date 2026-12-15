---
title: 'Les rapports E2E publiés disent qu''ils peuvent contenir le mot de passe de l''exécution'
type: chore
ticket: '3'
created: '2026-12-15'
status: built
baseline_revision: 'bb89e2c8715f5e4dd7f09d8d2c761da6f69d0750'
route: oneshot
route_source: auto
risk: medium
review: quick
review_source: pinned
lenses_ran: [quick]
review_loop_iteration: 0
context: []
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Quand un test E2E échoue en CI, le rapport Playwright publié en artefact (dépôt public) peut contenir le mot de passe de `dispatcher`. Il apparaît dans trois endroits : les paramètres de `fill()` dans la trace, la copie de la page (trace et `error-context.md`), et le POST du formulaire Keycloak dans le réseau de la trace. Pourtant, le readme et le commentaire du job disent ces secrets « masqués ». Vérifié par une sonde locale le 2026-12-15 : un marqueur saisi par `fill` ou par `evaluate` se retrouve dans la trace et dans `error-context.md`.

**Approach:** Décision de l'utilisateur (2026-12-15, option « Documenter ») : aucun réglage de trace ne change. Le readme et le commentaire du job disent que le masquage ne vaut que pour les journaux. Ils disent aussi que les rapports publiés peuvent contenir le mot de passe propre à l'exécution, sans risque puisqu'il est généré pour l'exécution et que la pile est détruite en fin de job. En local, les rapports peuvent contenir le mot de passe de `.env` : ils ne se partagent pas. La vérification existante (un secret absent ou vide fait échouer le job) garantit qu'un mot de passe neuf est généré à chaque exécution. Les exigences 2 à 5 de la story sont scindées dans `deferred-work.md` (décision de l'utilisateur, 2026-12-15).

</frozen-after-approval>

## Implementation Notes

Voie oneshot : deux fichiers de documentation, aucun changement de comportement.

- `readme.md` : « masqués dans les journaux » au job E2E ; paragraphe des artefacts complété (le mot de passe peut figurer dans la trace et le contexte d'erreur ; sans valeur en CI ; rapports locaux à ne pas partager).
- `.github/workflows/ci.yml` : commentaire de l'étape `.env` complété (artefacts non couverts par le masquage ; un secret absent ou vide fait échouer le job). Aucune ligne exécutable modifiée.
- Sonde locale (supprimée) : un marqueur saisi par `fill` apparaît 5 fois dans la trace, par `evaluate` encore dans la copie de page et `error-context.md` ; d'où la décision de documenter plutôt que de changer la saisie.
- Exigences 2 à 5 de la story : 4 entrées ajoutées à `deferred-work.md`.

## Verification

**Commands:**
- `docker run --rm -v "$PWD":/repo -w /repo rhysd/actionlint:1.7.12` -- expected: aucun problème
- `grep -n "masqu" readme.md .github/workflows/ci.yml` -- expected: chaque occurrence restreint le masquage aux journaux

## Review Triage Log

Revue rapide (1 lentille) : 4 constats — 0 high, 1 medium, 1 low, 1 false, 1 renvoyé à l'utilisateur.

- medium, patch : titre du frontmatter en YAML invalide (`qu'ils` non doublé) ; corrigé en `qu''ils`.
- low, patch : le commentaire CI attribuait le mot de passe neuf au contrôle `grep` ; il l'attribue désormais à `openssl rand`, le contrôle restant cité pour le secret absent ou vide.
- false : `source_plan: none` dans les quatre entrées scindées ; c'est le format prescrit par le découpage de l'étape 1 du workflow, et l'`evidence` nomme la story et la décision.
- renvoyé à l'utilisateur (hors du droit d'écriture du build) : le ticket de la story garde l'exigence 1 dans sa forme initiale et les exigences 2 à 5 scindées ; à mettre à jour par Sofia. Le `risk` du plan, abaissé à `low` sans décision de l'utilisateur, est remonté à `medium`, celui du ticket.
