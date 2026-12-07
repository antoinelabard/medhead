---
title: 'Les règles de décision et les erreurs explicites sont appliquées'
type: feature
ticket: '3'
created: '2026-12-07'
status: built
baseline_revision: '9685490846445585ea400ef0594b1739d7c8dab2'
route: full
route_source: auto
risk: medium
review: quick
review_source: pinned
lenses_ran: [quick]
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/initiative-medhead-plateforme/architecture-medhead-plateforme/architecture-medhead-plateforme.md'
  - '{project-root}/_bmad-output/initiative-medhead-poc/tickets/epic-recommandation-hopital/tickets/story-les-distances-routieres-departagent-les-candidats-via-osrm-plan.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** À distance égale, le choix n'est pas déterministe ; une spécialité hors référentiel ou une position hors de la zone couverte donnent un faux « aucun hôpital », et ce refus ne dit pas pourquoi.

**Approach:** Appliquer intégralement AD-9 : départage par lits puis nom, refus explicites `unknown-specialty` et `location-out-of-area` avant toute recherche, `no-hospital-available` avec son motif ; erreurs RFC 9457 `urn:medhead:problem:<code>`. Scénarios Cucumber pour chaque règle.

## Boundaries & Constraints

**Always:** AD-8, AD-9, AD-12, AD-15. Propres à cette story :
- départage, par la route comme en repli : distance en mètres arrondie, puis le plus de lits disponibles, puis le nom (ordre alphabétique français), puis l'identifiant pour un ordre total ;
- contrôles dans cet ordre : spécialité connue de `contracts/reference/specialties.json`, position dans `contracts/fixtures/bbox.json`, puis recherche ;
- motif de `no-hospital-available` dans le `detail` et dans la propriété `reason` : `specialty-not-offered` (aucun hôpital connu ne l'offre) ou `no-bed-available` (offerte, mais sans lit) ;
- les trois refus métier (`unknown-specialty`, `location-out-of-area`, `no-hospital-available`) en 422 ; 400 reste celui des requêtes mal formées (décision 2026-12-07) ;
- ni la spécialité ni les coordonnées dans les journaux ni dans le `detail`.

**Never:** authentification (story 4), réservation (story 5) ; changement de la présélection des *k* candidats.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| Égalité par les lits | jeu `tie`, trois hôpitaux au même point, 2, 4 et 4 lits | l'un des deux à 4 lits | — |
| Égalité totale sauf le nom | les deux à 4 lits : Babbage et Zoé | Hôpital Babbage | — |
| Égalité en repli | OSRM en échec, même situation | Hôpital Babbage, `degraded: true` | — |
| Spécialité inconnue | `specialty: "made-up-specialty"` (motif valide, hors référentiel) | refus `unknown-specialty` | aucune recherche |
| Hors zone | position hors de `bbox.json` | refus `location-out-of-area` | aucune recherche, aucun appel OSRM |
| Spécialité non offerte | spécialité du référentiel qu'aucun hôpital n'offre | `no-hospital-available`, `reason: specialty-not-offered` | — |
| Aucun lit | spécialité offerte, tous à 0 lit | `no-hospital-available`, `reason: no-bed-available` | — |

</frozen-after-approval>

## Code Map

- `services/recommendation-service/.../domain/HospitalRecommender.java` -- `byRoad` et `byCrowFlight` comparent la seule distance : ajouter le départage ; `shortlist` vide ne dit pas pourquoi.
- `services/recommendation-service/.../application/RecommendHospital.java` -- renvoie `Optional` : à remplacer par un résultat qui distingue recommandation, spécialité inconnue, hors zone et absence motivée.
- `services/recommendation-service/.../application/port/SpecialtyCatalog.java` + `adapters/out/reference/JsonSpecialtyCatalog.java` -- référentiel déjà chargé : à réutiliser pour `unknown-specialty`.
- `services/recommendation-service/.../adapters/out/reference/SpecialtiesReferenceProperties.java`, `pom.xml` (ressource `contracts/reference` embarquée), `Dockerfile` (copie du référentiel) -- modèle pour embarquer `bbox.json`.
- `services/recommendation-service/.../adapters/in/web/RecommendationsController.java` -- produit déjà `no-hospital-available` (422) par `ErrorResponseException`.
- `contracts/openapi/medhead-api.yaml` -- réponse 422 et schéma `ProblemDetail`.
- `contracts/fixtures/` -- `bbox.json` existe ; le test du registre vérifie que chaque jeu est valide et dans l'emprise.
- `services/recommendation-service/src/test/.../bdd/` et `features/recommandation.feature` -- étapes réutilisables.

## Tasks & Acceptance

**Execution:**
- [ ] `contracts/fixtures/tie.json` -- Ada (2 lits), Babbage (4), Zoé (4), même point à Camden (51.5390, -0.1426), `rheumatology`.
- [ ] `contracts/openapi/medhead-api.yaml` -- refus documentés (codes, statut), propriété `reason` facultative de `ProblemDetail`.
- [ ] `domain/` -- comparateur de départage partagé par `byRoad` et `byCrowFlight` ; `ServiceArea` (emprise, `contains`) ; motif d'absence calculé depuis les candidats.
- [ ] `application/RecommendHospital` -- contrôles ordonnés et résultat typé (recommandation, `UnknownSpecialty`, `OutOfArea`, `NoHospital(reason)`).
- [ ] `adapters/out/reference/` -- lecture de `bbox.json` (`MEDHEAD_RECOMMENDATION_SERVICE_SERVICE_AREA_FILE`, embarqué par défaut).
- [ ] `adapters/in/web/RecommendationsController` -- un Problem Details par refus, `type` `urn:medhead:problem:<code>`, `reason` pour l'absence.
- [ ] Tests -- domaine (départage route et repli, emprise, motifs) ; application (ordre des contrôles, aucun appel OSRM sur refus) ; contrat des refus contre l'OpenAPI ; journaux sans spécialité ni coordonnées ; Cucumber : égalité, spécialité non offerte, aucun lit, spécialité hors liste NHS, hors zone.
- [ ] `services/hospital-registry/pom.xml`, `compose.yaml`, `.env.example`, `readme.md` -- `tie.json` embarqué et chargé par défaut ; refus documentés.

**Acceptance Criteria:**
- Given la CI, when « Tests Java » tourne, then les scénarios égalité, aucun hôpital convenable (deux motifs), spécialité hors liste NHS et localisation hors zone passent.
- Given la PoC démarrée, when on poste une position hors du Grand Londres, then le refus `location-out-of-area` arrive sans appel OSRM.

## Implementation Notes

- Implémenté directement dans la session (sans sous-agent de code).
- Domaine : comparateur `PREFERENCE` (distance arrondie, lits décroissants, nom par `Collator` français, identifiant) partagé par `byRoad` et `byCrowFlight` ; `NoHospitalReason` et `noHospitalReason` sur toute la copie ; `ServiceArea`.
- Application : `RecommendationResult` scellé (`Recommended`, `UnknownSpecialty`, `OutOfArea`, `NoHospitalAvailable`) ; contrôles spécialité, puis zone, puis recherche ; référentiel lu une fois à la construction.
- Adaptateurs : `ServiceAreaConfiguration` lit `bbox.json` embarqué sous `area/` (`MEDHEAD_RECOMMENDATION_SERVICE_SERVICE_AREA_FILE`) ; contrôleur en `switch` sur le résultat, `reason` en propriété du `ProblemDetail`.
- Jeu `no-bed.json` ajouté (Hôpital Lovelace, 0 lit, `clinical-genetics`) : nécessaire au motif `no-bed-available`, aucun jeu existant ne l'illustrant. Jeux `tie` et `no-bed` embarqués et chargés par défaut.
- Vérifié : `./mvnw -B verify` vert (117 tests, 8 scénarios) ; via edge : Babbage, `location-out-of-area`, `unknown-specialty`, `no-bed-available`, `specialty-not-offered`, tous en 422 sauf la recommandation.

## Plan Change Log

## Review Triage Log

**Passe 1 (lens quick)** — high 0, medium 1, low 3, rejeté 1. Aucun intent_gap ni bad_plan.

| # | Constat | Verdict | Route | Preuve / action |
|---|---------|---------|-------|-----------------|
| 1 | La présélection des *k* coupe une égalité au *k*-ième rang selon l'ordre de la `ConcurrentHashMap` : avec k = 1 et le jeu `tie`, Ada ou Zoé possibles | medium | patch | Vérifié. `shortlist` trie avec le même comparateur que la décision (distance arrondie, lits, nom, identifiant) ; test sur trois ordres d'entrée, k = 1 et 2. Le « Never » du plan visait le choix de *k*, inchangé ; seul l'ordre à égalité devient déterministe (AD-9). |
| 2 | Motif calculé sur les seuls candidats : un hôpital au profil sans capacité compte comme n'offrant pas la spécialité | low | patch | Capacité négative impossible (`HospitalCapacity` la refuse). Cas restant limité à un profil publié sans capacité après rattrapage ; comportement documenté dans la Javadoc. |
| 3 | `MEDHEAD_RECOMMENDATION_SERVICE_SERVICE_AREA_FILE` absent de `.env.example` et de Compose | low | patch | Ajouté aux deux, valeur par défaut embarquée. |
| 4 | Readme : jeux par défaut annoncés `scenario.json` seul | low | patch | Phrase corrigée (quatre jeux). |
| 5 | « Hors zone sans appel OSRM » prouvé seulement par un test unitaire avec port simulé | low | rejeté | Le cas d'usage décide de l'appel ; `RecommendHospitalTest` le prouve avec un port qui échoue s'il est appelé. Un test d'intégration n'ajouterait aucune logique couverte. |

Vérification après patchs : `./mvnw -B verify` vert ; `docker compose config` valide.

## Design Notes

- Le départage utilise la distance arrondie au mètre : deux hôpitaux à quelques centimètres sont à égalité, comme deux hôpitaux au même point.
- Le motif `specialty-not-offered` se calcule sur toute la copie locale, pas sur les *k* présélectionnés.
- Dans le jeu `tie`, la spécialité `rheumatology` n'est utilisée par aucun autre jeu : il n'interfère pas avec les autres scénarios.

## Verification

**Commands:**
- `./mvnw -B verify` -- expected: BUILD SUCCESS, scénarios Cucumber verts.
- PoC : `POST` rhumatologie à Camden → Hôpital Babbage ; `POST` avec `latitude: 48.85, longitude: 2.35` → `location-out-of-area` ; `specialty: "made-up-specialty"` → `unknown-specialty`.
