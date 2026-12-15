---
title: 'Refactor sweep'
type: refactor
ticket: '6'
created: '2026-12-15'
status: built
baseline_revision: '26e25785490fe0d3977959f7ca9badeb8d49a013'
route: oneshot
route_source: auto
risk: low
review: quick
review_source: pinned
lenses_ran: [quick]
review_loop_iteration: 0
followup_review_recommended: false
context: []
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Les stories 3.1 à 3.5 ont laissé des éléments différés et un composant de recherche qui a grossi de story en story ; l'epic ne peut se clore sans les traiter ou les reporter explicitement.

**Approach:** Nettoyage seul, sans comportement nouveau :
1. La validation des coordonnées (`parseCoordinate`, bornes, format décimal) quitte `recommendation-search.ts` pour `coordinates.ts`, avec ses tests, comme `search-failure.ts` pour les refus de l'API.
2. `tests/e2e/` reçoit la configuration Prettier du frontend : ses fichiers se formatent dans le style du dépôt sans option.
3. readme, tests E2E en local : des exécutions répétées sur une même pile épuisent les lits ; `docker compose restart hospital-registry` les rétablit.
4. `deferred-work.md` : les deux reports de la story 3.1 marqués traités par la story 3.5 ; nouvelle entrée ouverte « images publiées sans attendre les E2E » (story 3.2, décision de l'utilisateur) ; étape Cucumber de la story 2.9 reportée à nouveau (les E2E partent d'une pile neuve).

Reportés explicitement : publication conditionnée aux E2E (workflow de publication, décision humaine) ; cache du navigateur Playwright et des couches Docker du job E2E (job d'environ 6 min, gain faible).

</frozen-after-approval>

## Implementation Notes

Voie oneshot : un déplacement de code et de tests, deux fichiers de configuration, deux retouches de documentation.

- `coordinates.ts` : `Axis` (désormais exporté), `LIMITS`, `DECIMAL`, `parseCoordinate` à l'identique ; `coordinates.spec.ts` : les 13 cas déplacés tels quels.
- `tests/e2e/.prettierrc` (copie de celle du frontend) et `.prettierignore` (rapports, `node_modules/`).
- Vérifié : `npm run test:ci` 102 tests, build OK, `prettier --check` sur `tests/e2e/` sans écart.

## Verification

**Commands:**
- `cd frontend && npm run test:ci && npm run build` -- expected: tests verts, build OK
- `cd tests/e2e && npx prettier --check .` -- expected: aucun écart
- PR : `gh pr checks` -- expected: tous verts, dont « Tests E2E »

## Review Triage Log

### 2026-12-15 — Review pass
- verdicts: 2 findings — low 1, false 1
  - `[false]` `[reject]` En-tête « Résolution des entrées ci-dessus » alors que les reports de la 3.1 n'étaient pas listés en haut — chaque ligne cite sa source (champ `deferred` du plan), traçable.
  - `[low]` `[patch]` Tableau des scénarios E2E du readme sans `logout.spec.ts` ni `no-hospital.spec.ts` — deux lignes ajoutées.
