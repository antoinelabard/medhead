---
epic: epic-recommandation-hopital
date: 2026-12-14
verdict: accepted-with-open-items
criteria: declared
headless: false
---

# Rétrospective — L'API recommande l'hôpital compétent le plus proche par la route et réserve un lit

## Epic summary

- Epic : `epic-recommandation-hopital` (`_bmad-output/initiative-medhead-poc/tickets/epic-recommandation-hopital/epic-recommandation-hopital.md`), critères déclarés (Requirements R1–R10, `Done when`).
- Tickets, dans l'ordre de construction (`tickets.py status`) : 2.1, 2.9, 2.2, 2.3, 2.4, 2.5, 2.6, 2.7, 2.8 — tous `status: built`, `state: review`. `pending_tickets` vide. Les neuf restent à `built` : aucun n'est encore marqué `done` (clôture par Sofia).
- Aucune préoccupation de départ signalée par l'utilisateur (« pas de priorité particulière »).

### Plages par plan (baselines ordonnées, historique linéaire de `develop`)

| Ticket | Plage | Commits hors fusion | Volume (+/−) | PR |
|---|---|---|---|---|
| 2.1 | `06c4ba9..df11e3b` | `87a88c9` | +2008 −14 | #14 |
| 2.9 | `df11e3b..fe6f71c` | `5672950` | +1882 −6 | #15 |
| 2.2 | `fe6f71c..9685490` | `f4e436a`, `73f920f` | +992 −68 | #16 |
| 2.3 | `9685490..0798387` | `b10f1d7` | +636 −45 | #17 |
| 2.4 | `0798387..1e91495` | `383eb4c` | +933 −17 | #18 |
| 2.5 | `1e91495..8e27468` | `171836f` | +803 −13 | #19 |
| 2.6 | `8e27468..9ccfea2` | `acc73e5` | +1535 −55 | #20 |
| 2.7 | `9ccfea2..a638b56` | `30e82ef` | +606 −25 | #21 |
| 2.8 | `a638b56..29de19d` (fin = HEAD de `develop`, inférée ; aucun travail postérieur) | `e45ca1f`, `a69c356` | +150 −34 | #22 |

Chaque plage contient une seule fusion, mesurée (`merge_count` = `merges_measured` = 1), aucune révision binaire. Epic entière : `06c4ba9..29de19d`, 156 fichiers, +9293 −25.

### Inventaire des preuves

- Lus : fichier d'epic ; `tickets.toml` ; les neuf plans (Intent, Design Notes, Implementation Notes, Review Triage Log, Verification) ; `deferred-work.md` ; sorties de `git_evidence.py` par plage.
- Fichiers de story : aucun (tickets non extraits, `description` et `verify` dans `tickets.toml`).
- Dossiers d'exécution (`<type>-*/`) : aucun.
- Compagnon : document d'architecture, ouvert seulement pour les AD cités.
- Rétrospective précédente : aucune (`epic-socle-plateforme` n'a pas de fichier de rétrospective).
- Journaux de session : transcription de la session courante uniquement (stories 2.6 à 2.8 et suivantes) ; celles des stories 2.1 à 2.5 ne sont pas disponibles ici. Les leçons de processus s'appuient donc sur les plans, pas sur les journaux.

## Findings

Sources : vues agrégées calculées dans la session (inventaire ci-dessus, `git diff 06c4ba9..29de19d`) ; revue `bmad-review` du diff de l'epic (lentilles adversarial, edge-case-hunter, verification-gap, lancées en sous-agents ; constats rapportés, puis revérifiés ici avant routage) ; vérification de bout en bout sur la PoC (section suivante). Les constats non revérifiés sont marqués « non vérifié ».

Disposition : **corriger** (action), **reporter** (avec contexte), **accepter** (écart consigné pour ne plus être relevé).

### Vues agrégées

- **Architecture** — aucune violation : les règles ArchUnit (AD-2) s'exécutent dans `./mvnw -B verify`, vert à `29de19d` ; aucune dépendance entre services hors Kafka. Vérifié et propre.
- **Taille** — aucune classe obèse : la plus grosse classe de production de l'epic fait 140 lignes (`OsrmTravelDistance`), le plus gros test 266 (`BedReservationCycleTest`). Vérifié et propre.
- **F1. Utilitaires de test dupliqués entre les deux services** — `support/KafkaTopics.java` et `support/Contracts.java` sont identiques au paquet près dans `hospital-registry` et `recommendation-service` ; `TopicRecords` (registre) et `TopicReader` (recommandation) font la même lecture de topic. Le plan 2.1 (Design Notes : « sa mise en commun relève du refactor sweep ») confiait cette factorisation au sweep ; le plan 2.8 n'en parle pas (ni traitée ni reportée). — **reporter** (module de test partagé : changement de build, pas un simple nettoyage). Leçon : le sweep a lu `deferred-work.md`, pas les Design Notes des plans.
- **F2. Validation entrante divergente** — `BedReservationListener.parse` (2.6, durci en revue) exige `ce_specversion`, `ce_id`, UUID canoniques et types textuels ; `StateRecordHandler` (2.9) ne vérifie que `ce_type` et convertit sans contrôle (`asLong()`, `asInt()` : `version` non numérique → 0, ignorée sans avertissement). Constat aussi des lentilles adversarial (n° 12) et edge-case. — **reporter** (producteur unique et interne, schémas testés côté producteur), même règle à appliquer aux deux consommateurs.
- **Spec ↔ réalisation** — voir F3, F4, F6 et le verdict.

### Frontières entre tickets (revue du diff, revérifiée)

- **F3. Réservation fantôme après `not-requested` (2.5 ↔ 2.6 ↔ 2.7)** — `KafkaBedReservationPublisher.publish` cesse d'attendre après 50 ms mais l'enregistrement reste dans le producteur, `delivery.timeout.ms` étant au défaut de 120 s. **Vu sur la PoC** : Kafka figé, deux réponses `not-requested` ; après reprise, le registre a confirmé ces deux réservations (trois confirmations pour Plumstead pour une seule réponse `requested`). Compromis connu (plan 2.5, Design Notes ; AD-5 « la confirmation fait foi ») mais la lettre de R2 (« renvoyée marquée réservation non demandée ») laisse croire qu'aucun lit n'est pris ; `ResilienceTest` (ordre 3) ne vérifie pas ce qui arrive après la reprise. Lentilles : adversarial n° 1, edge-case n° 1, verification-gap n° 2. — **décision de l'utilisateur (2026-12-14) : assumer et le dire** — réécrire R2 et AD-5 (« `not-requested` » = « non confirmée dans le délai, peut encore aboutir ») et figer le comportement par un test ; la durée de validité côté registre suit F9.
- **F4. Sur-réservation invisible pour l'appelant (2.5 ↔ 2.6, R3)** — aucun service ne consomme `bed-reservation-confirmed` ni `bed-reservation-rejected` (recherche dans `services/*/src/main` : seuls le registre les produit). **Vu sur la PoC** : quatre recommandations rapprochées « Fred Brooks, `requested` » pour deux lits ; le registre a confirmé deux demandes et rejeté deux (`no-bed-available`), sans que l'appelant le sache. Conforme à AD-5 (la copie locale est éventuellement cohérente), mais « la confirmation fait foi » n'a pas de lecteur. — **reporter** à l'epic qui affiche le résultat (page de recherche) ou à la tenue en charge ; à inscrire dans leurs Boundaries.
- **F5. Coordonnées des urgences dans les journaux d'OSRM (2.2, R7)** — `osrm-routed` journalise chaque requête avec son chemin. **Vu sur la PoC** : 20 lignes `/table/v1/driving/0.116000,51.504000;…` dans les journaux de `routing-service` en 30 minutes. R7 : « jamais dans une URL, un journal ». L'adaptateur Java ne journalise pas l'URL (plan 2.2), mais le service appelé le fait. Lentille adversarial n° 6. — **corriger** (`--verbosity WARNING` dans `infra/osrm/Dockerfile`, nouvelle étiquette d'image publiée par le workflow manuel, hitl).
- **F6. Coordonnées dans l'URL OSRM (2.2, R7)** — écart assumé par le plan 2.2 (Design Notes : « AD-12 vise l'API publique », appel sur le réseau `backend`), jamais reporté dans le fichier d'epic. — **accepter**, et réconcilier la formulation de R7 (proposition via Sofia).
- **F7. Remise à zéro de la base sans Kafka fige la copie locale (2.1 ↔ 2.9)** — les versions viennent des colonnes PostgreSQL et repartent à 1 sur une base neuve, alors que les topics compactés gardent des versions plus hautes ; `LocalHospitalView` ignore toute version inférieure (testé en 2.9). Le readme (`readme.md:197`, dépannage « password authentication failed ») fait supprimer **seulement** `medhead_postgres-data` : la procédure documentée déclenche le défaut. Lentilles adversarial n° 4, edge-case n° 3. Non reproduit ici (destructif). — **corriger** le readme (supprimer aussi `medhead_kafka-data`) ; **reporter** la correction de fond (versions qui survivent à la base).
- **F8. Console d'administration Keycloak exposée par `edge` (2.4)** — `https://localhost/auth/admin/master/console/` et le realm `master` répondent 200 via `edge` ; pas de `bruteForceProtected` dans `infra/keycloak/medhead-realm.json`. Lentille adversarial n° 8. — **corriger** (n'exposer que `/auth/realms/medhead/` et `/auth/resources/`, protection contre la force brute).
- **F9. Le registre rejoue un arriéré périmé (2.5 ↔ 2.6)** — `requestedAt` est contrôlé puis ignoré (`BedReservationListener.parse`) et le groupe lit depuis `earliest` : après une panne, des demandes de plusieurs jours décrémentent les lits. Déjà constaté sur la PoC en story 2.6 (Implementation Notes : trois demandes de la story 5 ont épuisé Fred Brooks). Lentille adversarial n° 2. — **reporter** (durée de validité d'une demande, motif de rejet `expired` : changement de schéma) à la tenue en charge.
- **F10. Le redémarrage du registre rend les lits consommés (2.1 ↔ 2.6)** — l'import compare les lits disponibles et réécrit la capacité des jeux à chaque démarrage. Choix explicite du plan 2.6 (Design Notes) pour la PoC ; lentille adversarial n° 3. — **accepter** pour la PoC (données factices), à revoir avant toute donnée réelle.
- **F11. Readiness possible avec une copie vide (2.1 ↔ 2.9)** — la readiness compare aux offsets de fin pris au démarrage ; si le relais n'a encore rien publié, la copie est « à jour » avec zéro hôpital. Reconnu par le commentaire de `compose.yaml` (l. 119-121). Lentilles adversarial n° 5, edge-case n° 2. Non reproduit. — **reporter**.
- **F12. Outbox jamais purgée** — aucune suppression dans `services/hospital-registry/src/main` ; 133 lignes publiées conservées sur la PoC. Bénin aujourd'hui, croissance continue sous la charge visée (AD-16). Lentille adversarial n° 9. — **reporter** à la tenue en charge (purge comme `ProcessedEventPurge`).
- **F13. Le disjoncteur compte les erreurs propres à une requête (2.2 ↔ 2.7)** — aucun `recordException`/`ignoreExceptions` dans `OsrmTravelDistance` : un `NoSegment` ou un 4xx ouvre le disjoncteur pour tous. Lentilles adversarial n° 13, edge-case n° 10. — **reporter** (faible : jeux factices dans l'emprise, vérifiés par `bbox.json`).
- **F14. Réessais illimités sans signal (2.6)** — `FixedBackOff(1000, UNLIMITED_ATTEMPTS)` : un enregistrement en échec persistant bloque sa partition sans métrique ni santé. Lentille adversarial n° 10, non vérifié en exécution. — **reporter** (tenue en charge, observabilité).
- **F15. Demande en attente avant le premier démarrage du registre non testée (2.5 ↔ 2.6)** — `auto-offset-reset: earliest` et `ReservationListenerStarter` ne sont protégés par aucun test (verification-gap n° 1) ; le défaut corrigé en revue 2.6 (rejet `unknown-hospital` définitif) pourrait revenir sans alerte. — **reporter** (test à ajouter).
- **F16. Jar du générateur contrôlé par une somme lue au même endroit (2.8)** — la SHA-1 vient du dépôt qui sert le jar, miroir compris : détecte une corruption, pas une substitution. Lentille adversarial n° 15. — **reporter** (épingler la SHA-256 attendue dans le dépôt).
- Rejetés ou acceptés sans action :
  - tombstones jamais produites par le registre (adversarial n° 11) : aucune suppression d'hôpital n'est demandée par l'epic. **Accepter.**
  - spécialité non revérifiée par le registre (adversarial n° 16, edge-case n° 6) : AD-5 confie la décision au registre sur les lits seuls. **Accepter.**
  - préchauffage dépendant de Londres (edge-case n° 11) : l'emprise est fixée par l'image OSRM. **Accepter.**
  - `initial_beds` non réécrit (edge-case n° 4, claim) : déjà rejeté en revue 2.6 avec sa justification.
  - `medhead-load-test` hors profil `load` (adversarial n° 7) : déjà reporté explicitement (`deferred-work.md`, epic tenue en charge).
  - perte de Kafka après rattrapage sans signal de fraîcheur (edge-case n° 9) : métriques `medhead_local_view_*` déjà réservées à la tenue en charge (plan 2.9, Never).

### Constats de comportement

- **F17. Premier appel OSRM froid dans une autre zone** — **vu sur la PoC** juste après un redémarrage de `recommendation-service` : le premier appel de cardiologie près de Fred Brooks a répondu par la route en 0,31 s, mais le premier appel près de Thamesmead (scénario route contre vol d'oiseau) est retombé sur le vol d'oiseau (`ResourceAccessException`, `degraded: true`, Beckton) ; les suivants ont répondu par la route (Plumstead). Le préchauffage de la story 2.7 (deux appels sur un seul trajet) ne couvre pas toute l'emprise ; la résolution « traité » de `deferred-work.md` est donc partielle. — **reporter** (avec la mesure de charge).

### Leçons de processus (sources : plans et `deferred-work.md` ; journaux des stories 2.1 à 2.5 indisponibles)

- **L1. Défaut de CI récurrent corrigé tard** — refus 429 de Maven Central : PR #10 (epic 1), #13 (décision de l'epic), #16 (reporté en 2.2), #21 (deux jobs relancés), #22 (push run en échec) ; corrigé seulement au sweep, en deux commits (`e45ca1f`, `a69c356`). Corriger un défaut de CI dès sa deuxième occurrence plutôt que de le reporter.
- **L2. Résolutions déclarées trop tôt** — 2.7 a d'abord noté le premier envoi Kafka « non reproduit » puis l'a rouvert ; le préchauffage OSRM noté « traité » ne l'est qu'en partie (F17). Une résolution ne s'écrit qu'avec la mesure qui la prouve, dans les conditions du constat d'origine.
- **L3. Migration appliquée puis modifiée** — 2.6 a modifié `V2__bed_reservations.sql` après son application locale (annulation manuelle de la base). Règle : une migration appliquée, même en local, ne se modifie plus ; on en ajoute une.
- **L4. Le sweep ne lit que `deferred-work.md`** — F1 montre qu'un engagement écrit dans les Design Notes d'un plan s'est perdu. Le sweep doit aussi relever les « relève du refactor sweep » des plans.
- **L5. Les revues par story ne voient pas les frontières** — F3, F4, F5, F7, F8 sont toutes à la jonction de deux stories ou entre le code et un service tiers ; aucune n'apparaissait dans les neuf revues rapides. Une revue des frontières (ou une vérification de bout en bout scriptée) à mi-epic les aurait vues plus tôt.
- **L6. Taille des stories** — 2.1 scindée avant démarrage (plan d'environ 3 000 tokens, décision du 2026-12-07) ; les autres stories ont tenu en une session.

## Behavior verification

PoC complète (`docker compose --profile app up -d --build --wait` à `29de19d`, secrets Keycloak temporaires dans l'environnement, absents du `.env` de l'utilisateur), via `edge` sur `https://localhost`, le 2026-12-14 :

- Sans jeton → 401 ; `GET /api/v1/specialties` → 200 sans jeton.
- Jeton `medhead-load-test` : cardiologie près de Fred Brooks → 200, Fred Brooks à 174 m, `degraded: false`, `reservation: requested` (premier appel 0,31 s, suivants environ 30 ms).
- Quatre appels rapprochés pour deux lits → quatre `requested` ; registre : deux confirmées, deux rejetées `no-bed-available` (F4).
- Route contre vol d'oiseau : premier appel `degraded: true` (Beckton, repli OSRM froid, F17), suivants Plumstead `degraded: false`.
- Spécialité hors NHS → 422 `urn:medhead:problem:unknown-specialty` ; hors zone → 422 `location-out-of-area` ; lits épuisés → 422 `no-hospital-available`, motif `no-bed-available`.
- OSRM figé (`docker compose pause routing-service`) → 200 `degraded: true` en 95 ms environ.
- Kafka figé → 200 `reservation: not-requested` en 65 ms ; compteur `medhead.reservation.publish.failures` à 2 ; après reprise, `requested`, et les deux demandes `not-requested` confirmées par le registre (F3).
- Journaux de `routing-service` : coordonnées présentes (F5) ; `https://localhost/auth/admin/master/console/` → 200 (F8).

Les jeux ont été épuisés par ces essais ; un redémarrage du registre les restaure (F10).

## Previous-retro follow-through

Aucun fichier de rétrospective précédente (`epic-socle-plateforme/epic-socle-plateforme-retrospective.md` absent) : rien à suivre.

## Action items

Propositions, rien n'est appliqué par la rétrospective. Les corrections passent par la boucle de build ; les réconciliations de tickets et de spécifications par Sofia (`bmad-agent-po`), sur décision de l'utilisateur.

**À faire avant de reprendre le verdict (bloquant) :**

1. **F5 — Plus de coordonnées dans les journaux d'OSRM.** — *Fait (story 2.10, PR #24).* `--verbosity WARNING` sur `osrm-routed` dans `infra/osrm/Dockerfile`, nouvelle étiquette d'image, publiée par le workflow « Données OSRM » (lancé par l'utilisateur, hitl), étiquette reportée dans `compose.yaml` et `IntegrationTest` ; test ou contrôle qui vérifie l'absence de `/table/v1/` dans les journaux du conteneur. Responsable : utilisateur (publication) et build (story). Sofia crée la story.

**À faire rapidement (non bloquant) :**

2. **F8 — Keycloak : n'exposer par `edge` que `/auth/realms/medhead/` et `/auth/resources/`**, 404 sur `/auth/admin` et le realm `master` ; `bruteForceProtected: true` dans le realm. Responsable : build (story). — *Fait (story 2.11, PR #25).*
3. **F7 — Readme, dépannage du mot de passe PostgreSQL : supprimer aussi `medhead_kafka-data`.** — *Fait (story 2.10, PR #24).* Correction d'une ligne. Responsable : build (avec la story 1 ou 2).
4. **F3 — Réconciliation de spécification (décision du 2026-12-14) :** reformuler R2 (fichier d'epic) et AD-5 (architecture) pour dire que `not-requested` signifie « non confirmée dans le délai, peut encore aboutir » ; étendre `ResilienceTest` (ordre 3) pour vérifier qu'après reprise la demande arrive bien sur le topic. Responsables : Sofia (R2), Winston (`bmad-agent-architect`, AD-5), build (test).
5. **F6 — Réconciliation de R7 :** l'URL interne d'OSRM porte les coordonnées (réseau `backend`) ; préciser que « jamais dans une URL » vise l'API publique, comme le plan 2.2. Responsable : Sofia.

**Reportés (à inscrire dans `deferred-work.md` ou dans les epics concernées) :**

6. Tenue en charge : F9 (durée de validité des demandes, motif `expired`), F12 (purge de l'outbox), F14 (signal sur réessais illimités), F17 (préchauffage OSRM sur toute l'emprise), F4 (lecteur des confirmations et rejets, ou Boundaries explicites). Responsable : Sofia, au découpage de l'epic.
7. F7 (fond : versions qui survivent à une base neuve), F11 (readiness sur copie vide), F13 (disjoncteur et erreurs propres à une requête), F15 (test de la demande en attente avant le premier démarrage du registre), F2 (même validation pour les deux consommateurs), F1 (module de test partagé), F16 (SHA-256 épinglée du générateur). Responsable : Sofia (prochain sweep ou stories dédiées).

**Leçons de processus :**

8. L4 — Le refactor sweep relève aussi les engagements « relève du refactor sweep » des Design Notes des plans, pas seulement `deferred-work.md`. Responsable : utilisateur (consigne pour les prochains sweeps).
9. L2 — Une résolution de `deferred-work.md` ne s'écrit qu'avec la mesure qui la prouve, dans les conditions du constat d'origine. Responsable : build.
10. L3 — Une migration Flyway appliquée, même en local, ne se modifie plus. Responsable : build ; candidat pour `bmad-project-context` (piège à consigner).
11. L1 et L5 — Corriger un défaut de CI dès sa deuxième occurrence ; ajouter à mi-epic une vérification de bout en bout scriptée (ou une revue des frontières entre stories). Responsable : utilisateur et Sofia (découpage des prochaines epics).

## Decision records

Proposés (difficiles à défaire, surprenants sans contexte, issus d'un vrai compromis ; aucun ADR dans le dépôt) :

- `hospitalId` dérivé du code de l'hôpital (UUID v3 de `medhead:hospital:<code>`) — plan 2.1, Design Notes ; commit `87a88c9`.
- Le réimport des jeux au démarrage restaure la capacité — plan 2.6, Design Notes ; commit `acc73e5`.

Décision de l'utilisateur (2026-12-14) : **aucun ADR**, les décisions restent dans les plans. Aucun fichier écrit.

## Acceptance verdict

**accepted-with-open-items** — repris le 2026-12-14 après les stories 2.10 et 2.11, selon la décision de l'utilisateur (« attendre la story 2.11 »). Critères déclarés (Requirements R1–R10, `Done when` du fichier d'epic).

- Tous les tickets sont terminés : `pending_tickets` vide (2.1 à 2.11 à `built`, état `review`).
- `Done when`, démontré en CI (`./mvnw -B verify`, PR #22, #24 et #25 vertes) et sur la PoC : scénarios BDD (Fred Brooks, sans lit, route contre vol d'oiseau, égalité, aucun hôpital, hors liste NHS, hors zone) ; 401 sans jeton, 200 avec ; événement de réservation à chaque recommandation, aucun sur refus ; capacité confirmée revenue dans la copie locale ; réponse dans le délai avec OSRM ou Kafka figé ; contrat OpenAPI publié, images démarrées par Compose.
- **R7 tenue** : story 2.10 (PR #24) ; PoC sur `develop` (`97884a3`) : aucune ligne `/table/v1/` ni coordonnée dans les journaux de `routing-service`, test `OsrmContainerTest.osrmDoesNotLogRequestCoordinates` en CI.
- **F8 corrigé** : story 2.11 (PR #25) ; PoC : console d'administration et realm `master` en 404 via `edge`, realm `medhead` en 200 ; verrouillage après 5 échecs prouvé par `KeycloakBruteForceTest`.
- Points ouverts suivis : actions 4 à 7 (F3 reformulation de R2 et AD-5, F6 reformulation de R7, reports vers la tenue en charge et le prochain sweep), leçons 8 à 11, et les entrées de `deferred-work.md` ajoutées par les stories 2.10 (Geofabrik, refus de dépendances Maven Central, qui ont imposé des relances sur les PR #23, #24 et #25).
- Observation de la reprise : après 49 minutes sans trafic, la première recommandation a répondu `not-requested`, les suivantes `requested` (connexion Kafka inactive refermée puis rouverte au premier envoi). Variante du report « premier envoi Kafka à froid » (epic tenue en charge), pas un critère de l'epic.

### Historique du verdict

- 2026-12-14, première passe : **rejected** (décision de l'utilisateur, « rejeté jusqu'à correction ») — R7 non tenue, coordonnées des urgences dans les journaux d'OSRM (F5).
- 2026-12-14, après la PR #24 : **rejected** — R7 tenue, mais story 2.11 ouverte (`pending_tickets`) ; décision de l'utilisateur : attendre la 2.11.
- 2026-12-14, après la PR #25 : **accepted-with-open-items**.

## Open questions

- F4 : qui lit `bed-reservation-confirmed` et `bed-reservation-rejected` ? L'appelant ne sait pas qu'une recommandation `requested` a été rejetée. À trancher au découpage de l'epic page de recherche ou tenue en charge.
- F10 : avant toute donnée réelle, le réimport au démarrage doit-il cesser de réécrire la capacité ? Accepté pour la PoC seulement.
- Les onze stories restent à `built` / `review` : leur passage à `done` et la clôture de l'epic reviennent à Sofia.
