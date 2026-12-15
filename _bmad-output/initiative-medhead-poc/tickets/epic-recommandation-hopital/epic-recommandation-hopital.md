---
type: epic
title: "L'API recommande l'hôpital compétent le plus proche par la route et réserve un lit"
parent: initiative-medhead-poc
covers: [R1, R2, R3, R4, R6, R7, R12, R13, R14]
sources:
  - _bmad-output/initiative-medhead-poc/initiative-medhead-poc.md
companions:
  - _bmad-output/initiative-medhead-plateforme/architecture-medhead-plateforme/architecture-medhead-plateforme.md
after: []
risk: high
status: done
---

# L'API recommande l'hôpital compétent le plus proche par la route et réserve un lit

## Description

Le cœur de la PoC : une API REST Java, décrite en OpenAPI et protégée par JWT, reçoit une spécialité NHS et des coordonnées GPS, interroge des données hospitalières factices, calcule les distances routières et renvoie l'hôpital le plus proche disposant d'un lit, puis publie l'événement de réservation. Elle gère les cas où rien ne convient, les égalités, et la panne d'un service factice. Les critères métier sont écrits en scénarios BDD.

## Outcome

Un appelant authentifié obtient la recommandation correcte du scénario de référence et des cas limites, prouvée par des tests automatisés en CI.

## Requirements

- R1 (parent R1): un appelant authentifié envoie une spécialité NHS et des coordonnées GPS à `POST /api/v1/recommendations` et reçoit l'hôpital le plus proche par la route offrant la spécialité avec au moins un lit disponible ; le scénario de référence renvoie Fred Brooks.
- R2 (parent R2): chaque recommandation publie une demande de réservation observée par un consommateur ; sans accusé du bus dans le délai, la recommandation est renvoyée marquée réservation non confirmée dans le délai (`not-requested`) et une métrique d'échec est incrémentée ; la demande peut encore aboutir après coup, la confirmation du registre fait foi.
- R3 (parent R2): le registre hospitalier confirme ou rejette chaque demande de réservation, sans jamais descendre sous zéro lit, et la capacité mise à jour parvient à la copie locale de la recommandation.
- R4 (parent R3): la proximité est la distance routière ; un jeu où l'hôpital le plus proche à vol d'oiseau n'est pas le plus proche par la route le démontre.
- R5 (parent R4): une spécialité absente des données de référence NHS est refusée avec une erreur explicite `unknown-specialty`.
- R6 (parent R14): sans hôpital convenable, l'API renvoie `no-hospital-available` avec son motif et ne publie aucun événement ; à distance égale, le plus de lits disponibles l'emporte, puis l'ordre alphabétique.
- R7 (parent R6): sans jeton, la recommandation est refusée (401), sans rôle `emergency-dispatcher` aussi (403) ; seules spécialité et coordonnées transitent, jamais dans une URL de l'API publique, un journal ou un événement, sans conservation ; l'appel interne à OSRM, sur le réseau `backend`, porte les coordonnées dans son URL (écart assumé, plan de la story 2.2).
- R8 (parent R13): avec OSRM ou Kafka coupé, l'API répond dans le délai avec un résultat dégradé (`degraded`, `reservation: "not-requested"`) ou une erreur explicite, démontré par un test avec le service coupé.
- R9 (parent R7): les critères métier sont des scénarios Cucumber rédigés en français, avec tests unitaires du domaine et tests d'intégration Testcontainers, tous exécutés en CI.
- R10 (parent R12): le contrat OpenAPI de la recommandation et les JSON Schema des événements sont publiés dans `contracts/` et validés par les tests ; les images démarrent avec le reste de la PoC en une commande Compose.

## Constraints

- Architecture AD-1 (propriété des données), AD-2 (hexagonal), AD-3 (topics déclarés), AD-4 (CloudEvents, versions, JSON Schema), AD-5 (cycle de réservation, délai de publication 50 ms), AD-6 (outbox), AD-7 (copie locale en mémoire, readiness), AD-8 (OSRM, *k* plus proches, délai 80 ms, disjoncteur, boîte englobante et `location-out-of-area`), AD-9 (règles de décision), AD-10 (Keycloak, `iss`, audience, rôle), AD-12 (contrat d'abord, Problem Details), AD-13 (PostgreSQL de `hospital-registry`, chemins lecture et écriture), AD-14, AD-15, AD-17, AD-18 (fixtures par `HospitalImportPort`, `BED_REPLENISH`).
- Stack et conventions de l'architecture ; versions déjà épinglées par epic-socle-plateforme.

## Done when

- Les scénarios BDD (scénario Fred Brooks, aucun hôpital convenable, égalité, distance routière contre vol d'oiseau, spécialité hors liste NHS) passent en CI.
- Un appel non authentifié est refusé ; un appel authentifié reçoit la recommandation.
- L'événement de réservation est observé par un consommateur de test à chaque recommandation, et jamais sans recommandation ; la capacité confirmée revient dans la copie locale.
- Avec un service factice coupé, l'API répond dans le délai avec une erreur explicite ou un résultat dégradé.
- Le contrat OpenAPI est publié et l'image Docker de l'API démarre avec le reste de la PoC.

## Boundaries

- R6 : cet epic protège l'API et fournit le fournisseur d'identité factice ; l'obtention du jeton côté navigateur appartient à epic-page-recherche.
- R7 : tests unitaires, d'intégration et BDD de l'API ; les tests front et E2E appartiennent à epic-page-recherche.
- La preuve de tenue en charge, le jeu `load-2000`, JMeter, Prometheus et Grafana appartiennent à epic-tenue-en-charge.
- `GET /api/v1/specialties` reste public.

## References

- parent — _bmad-output/initiative-medhead-poc/initiative-medhead-poc.md, Requirements R1–R4, R6, R7, R12–R14
- nhs — specs/Données_de_référence_sur_les_spécialités_NHS.md
- architecture — _bmad-output/initiative-medhead-plateforme/architecture-medhead-plateforme/architecture-medhead-plateforme.md, AD-1 à AD-10, AD-12 à AD-15, AD-17, AD-18, Consistency Conventions

## Notes

- Decision: 2026-12-07 — tracer bullet = story 1 : `POST /api/v1/recommendations` renvoie Fred Brooks depuis les événements du registre (PostgreSQL, outbox, Kafka, copie locale), classement à vol d'oiseau `degraded: true` (mode dégradé exigé par AD-8), sans OSRM ni authentification.
- Decision: 2026-12-07 — OSRM en story 2 (partie la moins certaine), Keycloak ensuite ; endpoint non authentifié sur `develop` entre-temps, rien n'étant déployé et les données étant factices.
- Decision: 2026-12-07 — image de données OSRM construite par un workflow manuel lancé par l'utilisateur (hitl) ; package GHCR rendu public si la CI doit le tirer.
- Decision: 2026-12-07 — Cucumber installé dès la story 1 avec le scénario Fred Brooks, chaque story ajoute ses scénarios ; pas de story de tests dédiée ; chaque story complète la section du readme de l'epic.
- Decision: 2026-12-07 — `GET /api/v1/specialties` reste public ; seule la recommandation exige un jeton.
- Decision: 2026-12-07 — 8 stories approuvées ; séquencement entièrement en chaîne (1 → 2 → 3 → 4 → 5 → 6 → 7 → 8) car les stories 2, 3 et 4 partagent le classement, le contrat OpenAPI et Compose ; refactor sweep en clôture.
- Decision: 2026-12-07 — la story 1 ajoute le cache CI du wrapper Maven (`~/.m2/wrapper`), après l'échec de téléchargement de Maven sur la PR #13.
- Decision: 2026-12-07 — la story 1, trop large pour une session (plan d'environ 3 000 tokens), est scindée avant démarrage : story 1 = le registre publie l'état des hôpitaux sur Kafka ; nouvelle story 9 = `POST /api/v1/recommendations` depuis la copie locale. Le parcours traceur couvre désormais les stories 1 et 9 ; ordre 1 → 9 → 2 → … → 8.
- Decision: 2026-12-07 — `no-hospital-available` renvoie 422 Unprocessable Content (requête valide sans résultat possible).
- Decision: 2026-12-07 — le registre déclare dès la story 1 les deux chemins de base, écriture et lecture (`MEDHEAD_HOSPITAL_REGISTRY_DB_WRITE_URL`, `_READ_URL`), conformément à AD-13.
- Decision: 2026-12-14 — rétrospective rejetée sur R7 (coordonnées dans les journaux d'OSRM) : stories 10 (journaux du routage, bloquante) et 11 (Keycloak via edge) ajoutées après le refactor sweep ; le verdict est repris une fois la story 10 faite (epic-recommandation-hopital-retrospective.md).
- Decision: 2026-12-14 — epic close à la demande de l'utilisateur : rétrospective acceptée avec points ouverts (epic-recommandation-hopital-retrospective.md, PR #26) ; stories 2.1 à 2.11 à done. Restent suivis hors de cet epic : reformulations de R2, R7 et AD-5 (actions 4 et 5 de la rétrospective), reports vers epic-tenue-en-charge et le prochain refactor sweep, entrées de deferred-work.md.
- Decision: 2026-12-15 — réconciliation demandée par la rétrospective (actions 4 et 5) : R2 précise que `not-requested` signifie « non confirmée dans le délai, peut encore aboutir » (décision de l'utilisateur du 2026-12-14, F3) ; R7 précise que « jamais dans une URL » vise l'API publique, l'URL interne d'OSRM portant les coordonnées (F6). Le test qui fige F3 est la story backlog « Une réservation non confirmée dans le délai aboutit après la reprise de Kafka ».
