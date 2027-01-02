---
type: epic
title: "La tenue en charge de l'API est prouvée et mesurée"
parent: initiative-medhead-poc
covers: [R8, R15]
sources:
  - _bmad-output/initiative-medhead-poc/initiative-medhead-poc.md
companions:
  - _bmad-output/initiative-medhead-plateforme/architecture-medhead-plateforme/architecture-medhead-plateforme.md
after: []
refined: true
risk: high
---

# La tenue en charge de l'API est prouvée et mesurée

## Description

Répond à la première préoccupation des parties prenantes : un plan JMeter versionné, joué hors CI contre l'image Docker d'une instance de l'API, prouve moins de 200 ms jusqu'à 800 requêtes par seconde. Prometheus et Grafana, dans leurs propres conteneurs, affichent en direct la latence p95/p99, le débit et le taux d'erreur face aux seuils ; un tableau de bord versionné est provisionné automatiquement. Les optimisations de l'API nécessaires pour atteindre les seuils font partie de cet epic.

## Outcome

Le comité dispose d'une mesure reproductible et observable de la tenue en charge, reprise telle quelle dans le reporting.

## Requirements

- R1 (parent R8): un plan JMeter versionné, joué hors CI contre une instance de `recommendation-service` limitée à 2 CPU et 1 Go, mesure sur un palier de 800 requêtes par seconde tenu plusieurs minutes le p95, le p99, les erreurs, les réponses `degraded` et `not-requested` ; un rapport versionné donne le débit le plus haut qui tient le critère (p99 inférieur à 200 ms, moins de 1 % d'erreurs, aucune réponse `degraded`, moins de 1 % de `not-requested`), l'écart à 800 req/s et son goulot mesuré. Tenir ce critère à 800 req/s reste la cible, à remesurer sur une machine qui donne réellement 2 CPU à l'instance (renégocié le 2027-01-02, voir Notes).
- R2 (parent R15): pendant le tir, un tableau de bord Grafana provisionné au démarrage affiche en direct la latence p95 et p99, le débit et le taux d'erreur de l'API, comparés aux seuils de 200 ms et 800 requêtes par seconde.
- R3 (parent R8): la mesure part d'une instance chaude : dès la première requête du tir, les distances sont routières sur toute l'emprise, et aucune demande de réservation n'est renvoyée `not-requested` faute de connexion Kafka établie (reports F17 et envoi Kafka à froid).
- R4 (parent R8): pendant et après un tir, l'outbox de `hospital-registry` ne grossit pas sans fin : les lignes relayées sont purgées (report F12).
- R5 (parent R8): le client Keycloak `medhead-load-test` n'existe que lorsque le profil `load` est actif ; hors de ce profil, aucun jeton `client_credentials` n'est délivré.

## Constraints

- Architecture AD-16 (JMeter hors CI, une instance sur `backend`, jeux `scenario` et `load-2000`, remise des lits active, jeton `medhead-load-test`), AD-15 (`/actuator/prometheus` sur 8081, histogramme de latence avec seuil à 200 ms, configuration provisionnée depuis `infra/`), AD-7, AD-8 (pas de mesure sur le chemin dégradé), AD-5 (délai d'accusé de 50 ms inchangé).
- Versions de l'architecture : Prometheus 3.13, Grafana 13.x, JMeter 5.6.3 ; profils Compose `observability` et `load`.
- La supervision tourne dans ses propres conteneurs, séparés de l'instance mesurée (Decision 2026-11-23).

## Done when

- Le rapport versionné (`tests/load/rapport-final/`) mesure le palier de 800 requêtes par seconde sur une instance limitée à 2 CPU et 1 Go, partie chaude, et donne le débit le plus haut qui tient le critère, l'écart à 800 req/s et son goulot.
- Pendant le test, le tableau de bord Grafana affiche latence p95/p99, débit et erreurs avec les seuils en référence.
- Le plan, la configuration de supervision et la procédure de lancement sont versionnés et décrits dans la section du readme propre à cet epic.

## Boundaries

- Le test de charge ne devient pas une étape de la CI (Decision 2026-11-23).
- La supervision de tous les services et la collecte des journaux appartiennent à initiative-socle-production.
- Aucun service ne lit `bed-reservation-confirmed` ni `bed-reservation-rejected` : l'appelant ignore qu'une recommandation `requested` a pu être rejetée. Accepté pour la PoC (AD-5, copie locale éventuellement cohérente), hors de cet epic ; à reprendre par la fondation production-ready (Decision 2026-12-15, rétrospective de epic-recommandation-hopital, F4).
- F9 (demandes périmées rejouées) et F14 (signal sur les réessais illimités) restent hors de cet epic, dans `_bmad-output/initiative-medhead-poc/deferred-work.md`, pour la fondation production-ready (Decision 2026-12-21).

## References

- parent — _bmad-output/initiative-medhead-poc/initiative-medhead-poc.md, Requirements R8, R15
- architecture — _bmad-output/initiative-medhead-plateforme/architecture-medhead-plateforme/architecture-medhead-plateforme.md, AD-5, AD-7, AD-8, AD-15, AD-16, Structural Seed (`tests/load/`, `contracts/fixtures/`)
- retrospective — _bmad-output/initiative-medhead-poc/tickets/epic-recommandation-hopital/epic-recommandation-hopital-retrospective.md, F9, F12, F14, F17

## Notes

- Decision: 2026-12-15 — reports à trancher au raffinement de cet epic (dans ou hors périmètre), chacun avec sa source :
  - F9 : le registre rejoue un arriéré de demandes périmées ; durée de validité d'une demande et motif de rejet `expired` (changement de schéma). Source : _bmad-output/initiative-medhead-poc/tickets/epic-recommandation-hopital/epic-recommandation-hopital-retrospective.md, F9.
  - F12 : l'outbox du registre n'est jamais purgée ; purge comme `ProcessedEventPurge`. Source : même rétrospective, F12.
  - F14 : réessais illimités du consommateur des demandes (`FixedBackOff`), sans métrique ni santé. Source : même rétrospective, F14.
  - F17 : le préchauffage d'OSRM ne couvre qu'un trajet ; premier appel froid ailleurs dans l'emprise → vol d'oiseau. Source : même rétrospective, F17.
  - Premier envoi Kafka à froid (`not-requested` au premier appel après démarrage ou inactivité) et client Keycloak `medhead-load-test` à réserver au profil `load`. Source : `_bmad-output/initiative-medhead-poc/deferred-work.md`, section « Traités » (reportés explicitement à cet epic).
- Decision: 2026-12-21 — critère de R8 : p99 < 200 ms à 800 req/s sur un palier de plusieurs minutes, erreurs < 1 %, p95 affiché.
- Decision: 2026-12-21 — reports retenus : démarrage à chaud (F17, envoi Kafka à froid), purge de l'outbox (F12), client de charge isolé au profil `load` ; F9 et F14 laissés à la fondation production-ready.
- Decision: 2026-12-21 — instance mesurée limitée à 2 CPU et 1 Go.
- Decision: 2026-12-21 — ordre : la mesure d'abord (traceur : jeu `load-2000`, profil `load`, plan JMeter, premier rapport sur la PoC telle quelle), puis la supervision, les optimisations guidées par les chiffres, les reports retenus et un refactor sweep.
- Constat 2026-12-21 : `recommendation-service` n'expose encore que `health` et `metrics`, sans histogramme ; ni profils `observability` et `load`, ni jeu `load-2000`, ni `tests/load/` ; la remise des lits existe (`MEDHEAD_HOSPITAL_REGISTRY_BED_REPLENISH`, désactivée par défaut).
- Decision: 2026-12-21 — découpage en 7 stories enchaînées (1 → 7, fichiers partagés : `compose.yaml`, configuration de `recommendation-service`, readme) ; traceur : story 1, « Un premier tir JMeter mesure la PoC telle quelle » ; la story 6 (optimisations) est raffinée une fois les chiffres connus.
- Decision: 2026-12-21 — l'agent lance les tirs de charge pendant le build ; le rapport final est versionné sous `tests/load/` avec la configuration du tir.
- Decision: 2026-12-21 — seul `recommendation-service` expose `/actuator/prometheus` dans cet epic ; écart assumé avec AD-15 (« chaque service »), la supervision de tous les services revenant à la fondation production-ready.
- Decision: 2026-12-21 — un tir ne compte que sans réponse `degraded` et avec moins de 1 % de `not-requested` au palier de 800 req/s (AD-8).
- Decision: 2026-12-30 — raffinement de la story 6 sur le tir de référence `tests/load/results/20261230T212802Z` (goulot : appel à OSRM, 98 % de `degraded` au palier) : périmètre et décisions dans la story 6 ; story 8 ajoutée avant elle pour le relais et l'index de purge de l'outbox (R4) ; ordre 5 → 8 → 6 → 7.
- Decision: 2027-01-01 — remplace la décision du 2026-12-30 : l'agent arrête et relance lui-même la pile de démonstration (projet `medhead`) autour des tirs, sans consulter l'utilisateur ; elle ne porte aucune donnée importante (choix utilisateur).
- Decision: 2027-01-01 — story 10, « Le registre traite les demandes de réservation au débit d'un tir », ajoutée après la story 8 (consommateur des demandes à ~400/s pour ~800 produites ; critère de retour à zéro de la story 8 reformulé) et placée avant la story 9 ; ordre 5 → 8 → 10 → 9 → 6 → 7 (choix utilisateur).
- Decision: 2027-01-01 — story 10 : critère 1 non tenu sur le disque de la machine (`fsync` du WAL de PostgreSQL, SSD SATA) ; jugé tenu sur un tir PostgreSQL et Kafka en tmpfs, avec la réserve d'une demande à ~600 req/s (choix utilisateur). Story 11, « Les tirs de charge ne dépendent pas du disque de la machine », ajoutée avant la story 9 ; ordre 5 → 8 → 10 → 11 → 9 → 6 → 7 ; instance mesurée inchangée (2 CPU, 1 Go), machine plus puissante gardée en recours si le CPU bloque encore (choix utilisateur).
- Decision: 2027-01-01 — story 6 découpée : la story 9, « Le chemin OSRM et le tir de charge sont observables » (métriques OSRM et `degraded`, JMeter à connexions réutilisées, début du tir compté, nouveau tir de référence), passe avant elle ; le plan de la story 6 s'écrit sur ce tir ; ordre 5 → 8 → 9 → 6 → 7 (choix utilisateur).
- Decision: 2026-12-29 — démarrage sous forte charge (rafale du début de tir) reporté de la story 3 à la story 6 (choix utilisateur) ; 2026-12-30 — porté par le critère 6 de la story 6, qui couvre aussi R3 (choix utilisateur).
- Decision: 2027-01-02 — critère de R1 renégocié (choix utilisateur) : la story 6 ne tient pas p99 < 200 ms à 800 req/s sur la machine des mesures (4 CPU partagés par tous les conteneurs du tir ; l'instance n'obtient que ~1,1 de ses 2 CPU). Deux tirs finaux : 800 req/s servies, 0 % d'erreurs, p99 385 et 457 ms, 94 à 95 % de `degraded` ; critère tenu jusqu'à 200 req/s (`tests/load/rapport-final/synthese.md`, PR #65). R1 et « Done when » demandent désormais la mesure honnête (débit le plus haut tenu, écart, goulot) ; 800 req/s reste la cible de R8, à remesurer sur une machine plus puissante par la fondation production-ready (entrée dans `deferred-work.md`). Story 7 (refactor sweep) puis rétrospective.
