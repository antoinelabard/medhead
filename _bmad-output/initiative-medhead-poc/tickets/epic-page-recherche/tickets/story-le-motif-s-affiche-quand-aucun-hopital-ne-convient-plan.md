---
title: "Le motif s'affiche quand aucun hôpital ne convient"
type: feature
ticket: '3'
created: '2026-12-15'
status: built
baseline_revision: 'b0d041d178498dffdfaccf62fde599341d483e11'
route: full
route_source: pinned
risk: medium
review: quick
review_source: pinned
lenses_ran: [quick]
review_loop_iteration: 0
followup_review_recommended: false
context:
  - '{project-root}/_bmad-output/initiative-medhead-poc/tickets/epic-page-recherche/epic-page-recherche.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Après le traceur, tout échec de recommandation donne le même message générique. L'utilisateur ne sait pas si aucun hôpital ne convient, si sa position est hors zone, ou si le service est indisponible (epic R2, deuxième `Done when`).

**Approach:** La page lit les Problem Details du contrat et affiche un message en français selon le `type` :
- `no-hospital-available` affiche aussi son motif (`reason`), par exemple spécialité non proposée ou aucun lit disponible ;
- `location-out-of-area` ;
- `unknown-specialty`.

Un 401 relance la connexion. Les autres erreurs HTTP ou réseau, ou une réponse illisible, donnent « service indisponible, réessayer ». Un nouveau résultat ou une nouvelle erreur remplace toujours le précédent. Un scénario E2E « aucun hôpital » est ajouté au job de la story 2.

## Boundaries & Constraints

**Always:**
- AD-12 : types et motifs lus depuis le contrat OpenAPI (Problem Details, `urn:medhead:problem:*`), messages en français.
- Un `type` ou un `reason` inconnu donne un message générique qui ne perd pas la réponse : le `title` de l'API est affiché.
- Une réponse `degraded` reste un succès, comme au traceur.

**Never:**
- message construit à partir du `detail` brut de l'API sans repli ;
- coordonnées reprises dans un message d'erreur ;
- changement du contrat ou de l'API.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Spécialité non proposée | `vascular-surgery`, `51.4990, -0.1190` | « Aucun hôpital disponible » + motif « aucun hôpital ne propose cette spécialité » | — |
| Aucun lit | jeu `no-bed`, `clinical-genetics`, `51.5000, -0.1000` | « Aucun hôpital disponible » + motif « aucun lit disponible » | — |
| Hors zone | coordonnées hors de la boîte englobante | « Position hors de la zone couverte » | — |
| Spécialité inconnue | code absent du référentiel (réponse simulée en test unitaire) | « Spécialité inconnue » | — |
| Session refusée | 401 | connexion relancée | — |
| Service indisponible | 503, 500, erreur réseau, corps illisible | « Service indisponible, réessayer » | — |
| Enchaînement | erreur puis succès, ou l'inverse | seul le dernier état est affiché | — |

</frozen-after-approval>

## Code Map

- `frontend/src/app/recommendation/` -- état de la recherche (story 1) : ajouter un état d'erreur typé et la correspondance `type`/`reason` → message.
- `frontend/src/app/api/generated/model/problem-detail.ts` -- modèle généré des Problem Details (lecture).
- `contracts/openapi/medhead-api.yaml` -- liste des types et motifs (lecture).
- `tests/e2e/` -- scénario « aucun hôpital » : `vascular-surgery`, motif affiché.
- `readme.md` -- section « Page de recherche » : motifs affichés.

## Tasks & Acceptance

**Execution:**
- [x] Correspondance Problem Details → message, avec repli sur le `title` ; 401 → connexion ; autres → indisponible.
- [x] Tests Vitest : un cas par ligne de la matrice.
- [x] Scénario E2E « aucun hôpital ».
- [x] Readme.

**Acceptance Criteria:**
- Given la PoC, when `dispatcher` demande `vascular-surgery` à `51.4990, -0.1190`, then « Aucun hôpital disponible » et le motif s'affichent, en scénario E2E vert en CI.
- Given chaque ligne de la matrice, when le test Vitest simule la réponse, then le message attendu s'affiche et aucun état précédent ne reste.

## Spec Change Log

## Implementation Notes

- Implémenté par un sous-agent depuis le plan.
- `search-failure.ts` : erreur de l'API → message. Types `urn:medhead:problem:*` en constantes (le client généré n'a pas d'enum pour `type`), motifs depuis `ProblemDetailReasonEnum`. Seuls les 422 sont lus ; `detail` jamais affiché ; type ou motif inconnu → `title` de l'API en motif ; 401 → rien affiché, l'intercepteur de session de la 3.5 relance la connexion (réutilisé) ; tout le reste → « Service indisponible, réessayer. ».
- `recommendation-search.ts` : états « refusé » et « indisponible » à la place du message générique ; validation et « Ma position » (3.4) inchangées.
- E2E `tests/e2e/no-hospital.spec.ts` : `vascular-surgery` à `51.4990, -0.1190` → alerte et motif, pas de résultat.
- PoC vérifiée : `clinical-genetics` à `51.5000, -0.1000` → `no-bed-available` ; Paris → `location-out-of-area` ; `vascular-surgery` → `specialty-not-offered`. « Spécialité inconnue » inatteignable par la page (liste fermée) : test unitaire seul, comme prévu.

## Verification

**Commands:**
- `cd frontend && npm run test:ci` -- expected: tests verts
- PoC, pile démarrée : `cd tests/e2e && npx playwright test` -- expected: Fred Brooks et « aucun hôpital » verts
- PR : `gh pr checks` -- expected: tous verts, dont « Tests E2E »

## Review Triage Log

### 2026-12-15 — Review pass
- verdicts: 0 findings — revue rapide sans constat (matrice, contrat, `detail`, coordonnées, enchaînement et 401 vérifiés par le relecteur).

## Auto Run Result

- **Changement** : message en français par refus de l'API, avec le motif quand aucun hôpital ne convient ; service indisponible distingué ; scénario E2E « aucun hôpital ».
- **Fichiers** : `frontend/src/app/recommendation/search-failure.ts` (nouveau), `recommendation-search.ts` et son test, `tests/e2e/no-hospital.spec.ts`, `readme.md`.
- **Revue** : aucun constat. Revue de suivi : non.
- **Vérification** : `npm run test:ci` 102 tests, build OK, E2E local 6/6, trois lignes de la matrice reproduites sur la PoC.
- **Risques résiduels** : aucun connu.
