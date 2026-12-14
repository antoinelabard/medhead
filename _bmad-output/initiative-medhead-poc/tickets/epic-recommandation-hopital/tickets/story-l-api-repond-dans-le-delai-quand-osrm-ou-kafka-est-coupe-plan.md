---
title: "L'API répond dans le délai quand OSRM ou Kafka est coupé"
type: feature
ticket: '7'
created: '2026-12-14'
status: built
baseline_revision: '9ccfea2367fd5b725ff7f581fb0a27d793ea3ef3'
route: full
route_source: auto
risk: medium
review: quick
review_source: pinned
lenses_ran: [quick]
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/initiative-medhead-plateforme/architecture-medhead-plateforme/architecture-medhead-plateforme.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** Rien ne prouve que l'API tient son délai quand OSRM ou Kafka tombe : sans disjoncteur, chaque recommandation paie le délai OSRM complet pendant une panne, et le premier appel OSRM après démarrage retombe sur le vol d'oiseau (R8).

**Approach:** Disjoncteur Resilience4j autour de l'appel OSRM, qui passe directement au classement à vol d'oiseau (`degraded: true`) tant qu'il est ouvert ; préchauffage d'OSRM avant que le service se déclare prêt ; tests d'intégration qui coupent un OSRM et un Kafka dédiés et vérifient délai, dégradation, `not-requested`, métrique et retour à la normale.

## Boundaries & Constraints

**Always:** AD-5, AD-7, AD-8, AD-15, AD-17. Propres à cette story :
- `io.github.resilience4j:resilience4j-circuitbreaker` 2.4.0, sans starter Spring ; réglages : fenêtre glissante de 10 appels, au moins 5 appels, ouverture à 50 % d'échecs, 2 appels d'essai en semi-ouvert ; durée d'ouverture `MEDHEAD_RECOMMENDATION_SERVICE_ROUTING_BREAKER_OPEN_DURATION` (5 s) ;
- disjoncteur ouvert : aucun appel HTTP, échec immédiat vers le repli ; transitions journalisées sans coordonnées ;
- délai OSRM inchangé (80 ms par appel), délai de publication inchangé (50 ms) ; avec Kafka coupé, aucune attente au-delà du délai de publication, `reservation: "not-requested"`, compteur `medhead.reservation.publish.failures` + 1 par recommandation ;
- préchauffage OSRM : appels `table` répétés (5 s au plus) avant la fin du démarrage, hors disjoncteur ; échec du préchauffage journalisé, démarrage poursuivi ;
- copie locale prête et servie pendant la coupure de Kafka (AD-7).

**Never:** disjoncteur sur Kafka (AD-5 borne déjà l'envoi) ; message de réservation factice pour préchauffer ; arrêt des conteneurs partagés par la suite de tests ; changement des délais par défaut.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| OSRM figé | conteneur OSRM en pause | 200 `degraded: true`, réponse sous 500 ms | repli à vol d'oiseau |
| Disjoncteur ouvert | après 5 échecs | 200 `degraded: true` sans appel HTTP | — |
| Retour d'OSRM | OSRM repris, durée d'ouverture écoulée | appels d'essai, puis `degraded: false` | — |
| Kafka figé | conteneur Kafka en pause, copie prête | 200 `reservation: "not-requested"`, compteur + 1, réponse sous 500 ms | avertissement sans contenu |
| Démarrage | OSRM froid | première recommandation après « prêt » : `degraded: false` | préchauffage en échec : avertissement |

</frozen-after-approval>

## Code Map

- `services/recommendation-service/.../adapters/out/routing/OsrmTravelDistance.java` -- appel `table` (`RestClient`, délai de connexion et de lecture = `timeout`), `TravelDistanceUnavailableException` sur tout échec : y entourer l'appel du disjoncteur ; préchauffage sur le client brut.
- `.../adapters/out/routing/RoutingProperties.java` -- ajouter la durée d'ouverture ; `application.yml` `medhead.recommendation-service.routing`.
- `.../application/RecommendHospital.java` -- repli déjà en place sur `TravelDistanceUnavailableException` : inchangé.
- `.../adapters/out/kafka/KafkaBedReservationPublisher.java` -- échéance unique, compteur, préchauffage des métadonnées (`ApplicationRunner`) : modèle pour le préchauffage OSRM ; inchangé.
- `src/test/.../support/IntegrationTest.java` -- conteneurs statiques partagés (à ne pas couper) ; `support/Dispatcher` (jetons `jwt()`), `support/StateEventPublisher` (jeux) ; `adapters/out/routing/OsrmTravelDistanceTest` (faux serveur HTTP).
- Mesure du 2026-12-14 sur la PoC, deux redémarrages : premier envoi Kafka `requested` les deux fois (report de la story 5 non reproduit, préchauffage des métadonnées suffisant) ; premier appel OSRM en repli une fois sur deux (report de la story 2 confirmé).

## Tasks & Acceptance

**Execution:**
- [ ] `services/recommendation-service/pom.xml`, `pom.xml` racine -- `resilience4j-circuitbreaker` 2.4.0 épinglé.
- [ ] `adapters/out/routing/` -- disjoncteur dans `OsrmTravelDistance`, journal des transitions ; `OsrmWarmUp` (`ApplicationRunner`) ; propriété de durée d'ouverture.
- [ ] Tests unitaires -- disjoncteur contre le faux serveur : ouverture après échecs, échec immédiat sans requête, semi-ouvert puis fermeture ; préchauffage qui réessaie puis abandonne.
- [ ] `src/test/.../ResilienceTest` -- Kafka et OSRM dédiés, mis en pause puis repris : toute la matrice, délai de réponse mesuré, compteur lu dans le `MeterRegistry`.
- [ ] `compose.yaml`, `.env.example`, `readme.md` -- durée d'ouverture ; comportement en panne documenté.
- [ ] `deferred-work.md` -- section « Traités » : préchauffage OSRM traité ; premier envoi Kafka non reproduit (mesure ci-dessus).

**Acceptance Criteria:**
- Given la CI, when « Tests Java » tourne, then `ResilienceTest` prouve chaque ligne de la matrice.
- Given la PoC démarrée, when on arrête `routing-service` puis qu'on recommande, then `degraded: true` ; when on arrête `kafka`, then `reservation: "not-requested"` et le compteur augmente sur `/actuator/metrics`.

## Implementation Notes

- Implémenté directement dans la session (sans sous-agent de code).
- `OsrmTravelDistance` : disjoncteur Resilience4j 2.4.0 (fenêtre de 10 appels, 5 au moins, 50 %, 2 essais en semi-ouvert, durée d'ouverture configurable), `CallNotPermittedException` traduite en `TravelDistanceUnavailableException` ; transitions journalisées ; `warmUp()` hors disjoncteur. `OsrmWarmUp` (`ApplicationRunner`) : jusqu'à deux réponses dans le délai, 5 s au plus.
- `RoutingProperties.breakerOpenDuration` (positive, refusée sinon) ; version épinglée dans le `pom.xml` racine.
- Tests : `OsrmCircuitBreakerTest` (ouverture, échec immédiat sans requête, semi-ouvert puis fermeture, préchauffage hors disjoncteur) ; `ResilienceTest` (Kafka et OSRM dédiés mis en pause, délais réels 80 ms et 50 ms, budget de 500 ms) stable sur trois exécutions.
- Vérifié : `./mvnw -B verify` vert (169 tests). PoC (secrets Keycloak temporaires) : `routing-service` arrêté → `degraded: true`, 100 ms puis 15 à 30 ms une fois le disjoncteur ouvert, retour par la route après reprise ; `kafka` arrêté → `not-requested` en moins de 70 ms, compteur de 0 à 3, `requested` après reprise.
- Écart au plan : la mesure de la Code Map (« premier envoi Kafka `requested` ») ne tient pas. Sur quatre redémarrages, une première recommandation a répondu `not-requested`. Le report de la story 5 reste donc ouvert : nouvelle entrée dans deferred-work.md (epic tenue en charge), seul le préchauffage OSRM est noté traité.

## Plan Change Log

## Review Triage Log

**Passe 1 (lens quick)** — high 0, medium 2, low 8, rejeté 3. Aucun intent_gap ni bad_plan.

| # | Constat | Verdict | Route | Preuve / action |
|---|---------|---------|-------|-----------------|
| 1 | `ResilienceTest` ne prouve pas l'ouverture du disjoncteur : sans lui, 8 appels à 80 ms passeraient aussi | medium | patch | Vérifié. Test déplacé dans le paquet de l'adaptateur : état `OPEN` exigé après la panne ; l'absence d'appel HTTP reste prouvée par `OsrmCircuitBreakerTest`. |
| 2 | Retour d'OSRM : seul `degraded: false` attendu, même sans disjoncteur | low | patch | État `CLOSED` exigé après reprise. |
| 3 | Avertissements de la matrice non vérifiés | low | patch | Sortie capturée : avertissement Kafka présent, sans coordonnées ni spécialité ; avertissement de préchauffage dans `OsrmCircuitBreakerTest`. |
| 4 | Ligne « Démarrage » non liée au préchauffage (la sonde du conteneur appelle déjà OSRM) | low | rejeté | Exact, mais un OSRM réellement froid ne se reproduit pas en test ; le préchauffage est prouvé contre un faux serveur et le défaut observé sur la PoC. |
| 5 | Retour de Kafka non testé | medium | patch | Après reprise, attente d'une recommandation `requested`. |
| 6 | Tests dépendants de l'ordre (AD-17) | low | rejeté | Ordre fixé et documenté : le premier test doit être la première recommandation du contexte ; aucun test ne dépend d'un ordre implicite. |
| 7 | Préchauffage : une avalanche d'avertissements « falling back » alors qu'aucun repli n'a lieu | low | patch | Vérifié. Journalisation déplacée dans `distancesMeters` (vraies recommandations) ; messages d'exception sans coordonnées ; aucun avertissement par appel quand le disjoncteur est ouvert. |
| 8 | Boucle de préchauffage sans pause après une interruption | low | patch | Interruption : arrêt du préchauffage. |
| 9 | Définition des conteneurs dupliquée | low | patch | `support/Containers` (sans bloc statique, pour ne pas démarrer les conteneurs partagés), utilisé par `IntegrationTest` et `ResilienceTest`. |
| 10 | Ligne de plus de 120 caractères dans `OsrmTravelDistanceTest` | low | patch | Ligne coupée. |
| 11 | Code Map et cases du plan non mis à jour après la mesure contraire | low | rejeté | Correctif sur le plan de ce build ; l'écart est tracé dans les Implementation Notes et deferred-work.md. |

Vérification après patchs : `./mvnw -B clean verify` vert (169 tests).

## Design Notes

- Pause plutôt qu'arrêt : un conteneur figé laisse les connexions sans réponse, cas le plus coûteux en délai ; un arrêt donne un refus immédiat, déjà couvert par `OsrmTravelDistanceTest`.
- Avec Kafka figé, le producteur garde la demande en mémoire et peut la livrer au retour de Kafka : la réponse dit « non demandée » mais le registre peut confirmer. Compromis d'AD-5 (« la confirmation fait foi »), déjà tracé en story 5.

## Verification

**Commands:**
- `./mvnw -B verify` -- expected: BUILD SUCCESS.
- PoC : `docker compose stop routing-service` puis `POST` → `degraded: true` ; `docker compose stop kafka` puis `POST` → `not-requested`, compteur `medhead.reservation.publish.failures` en hausse (port de gestion 8081, lu depuis le réseau `backend`) ; services redémarrés ensuite.
