- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-socle-plateforme/tickets/story-chaque-push-et-pr-declenche-un-pipeline-qui-teste-builde-et-plan.md`
  summary: Pour la story 1.6, exiger les checks `Tests Java` et `Tests Angular` (ou un job agrégé) plutôt que les jobs d'images de la matrice.
  evidence: Quand les tests échouent, le job `images` est sauté sous le nom littéral `Image ${{ matrix.service }}` (exécution 46402408520) et GitHub compte un job sauté comme réussi pour les checks requis : exiger seulement `Image frontend` / `Image recommendation-service` ne bloquerait pas une PR aux tests rouges.
- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-socle-plateforme/tickets/story-kafka-demarre-avec-ses-cinq-topics-declares-plan.md`
  summary: Épingler la version du frontend BuildKit (`# syntax=docker/dockerfile:1` → version exacte) dans tous les Dockerfile.
  evidence: `docker/dockerfile:1` est une étiquette mouvante, contraire à « versions exactes épinglées » ; motif présent dans les quatre Dockerfile depuis la story 1.1 (relevé en revue de la story 1.4).

- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-recommandation-hopital/tickets/story-refactor-sweep-plan.md`
  summary: Le job Tests Angular échoue en 429 quand le cache du générateur OpenAPI est absent.
  evidence: PR #21, exécution 49297247374 (push sur une branche neuve) : « Cache not found » puis `Request failed with status code 429` sur le jar 7.27.0, deux fois ; une exécution de push ne voit que les caches de sa branche et de `main`, pas ceux de `develop`. L'exécution de PR, qui voit le cache de `develop`, passe.

- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-recommandation-hopital/tickets/story-aucune-coordonnee-d-urgence-n-apparait-dans-les-journaux-du-r-plan.md`
  summary: Le workflow « Données OSRM » ne peut plus construire l'image en CI : Geofabrik refuse les connexions des runners GitHub ; toute nouvelle étiquette est construite et poussée en local.
  evidence: PR #24, exécution 49323889943, deux essais : `dial tcp 95.217.45.61:443: connect: connection refused` sur `greater-london-260101.osm.pbf`, alors que le même fichier répond depuis le poste de l'utilisateur (HTTP 206 en 0,3 s). Image `2026-12-14.1` construite et poussée en local le 2026-12-14. Pistes : héberger l'extrait vérifié (release GitHub, GHCR) ou partir de l'image précédente.
- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-recommandation-hopital/tickets/story-aucune-coordonnee-d-urgence-n-apparait-dans-les-journaux-du-r-plan.md`
  summary: Les builds Docker des services Java échouent encore quand Maven Central refuse une dépendance (pas seulement la distribution Maven) ; configurer un miroir de repli pour les dépendances.
  evidence: PR #24, exécution 49323934041 (pull_request), images hospital-registry et recommendation-service : `Non-resolvable parent POM … spring-boot-starter-parent:pom:4.1.3 (absent): Could not transfer artifact … from/to central` ; une relance a suffi. Les réessais de la story 2.8 couvrent le wrapper et `dependency:go-offline`, pas ce refus.

- source_plan: `_bmad-output/backlog/story-les-builds-maven-resistent-aux-refus-de-maven-central-plan.md`
  summary: Dans les builds Docker des services Java, la distribution Maven reste téléchargée depuis Maven Central seul (5 essais espacés) ; le repli sur le miroir Google n'existe que dans le job Tests Java.
  evidence: revue de la story backlog 1 ; `services/*/Dockerfile`, couche `./mvnw -q -v`. Piste : même repli que l'étape « Téléchargement de Maven » de `ci.yml` (`MVNW_REPOURL` vers le miroir après échec, puis renommage du dossier au nom haché de Maven Central).

- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-page-recherche/tickets/story-le-scenario-fred-brooks-passe-en-e2e-playwright-dans-la-ci-plan.md`
  summary: Les images sont publiées sur `develop` et `main` sans attendre le job Tests E2E (`images` dépend seulement des deux jobs de tests).
  evidence: revue de la story 3.2 ; le merge est bloqué par la règle de branche tant que « Tests E2E » n'est pas vert, seul un échec E2E propre au commit de merge publierait quand même. Conditionner la publication aux E2E modifie le workflow de publication : décision de l'utilisateur.

- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-recommandation-hopital/epic-recommandation-hopital-retrospective.md`
  summary: Une base PostgreSQL neuve avec des topics Kafka conservés fige la copie locale : les versions repartent à 1 et sont ignorées (F7, fond).
  evidence: LocalHospitalView ignore toute version inférieure ; le readme fait désormais supprimer aussi `medhead_kafka-data` (PR #24), la cause reste.
- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-recommandation-hopital/epic-recommandation-hopital-retrospective.md`
  summary: recommendation-service peut se déclarer prêt avec une copie locale vide si le relais d'outbox n'a encore rien publié (F11).
  evidence: La readiness compare aux offsets de fin pris au démarrage ; reconnu par le commentaire de `compose.yaml` ; risque aussi pour le job E2E (retries: 0).
- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-recommandation-hopital/epic-recommandation-hopital-retrospective.md`
  summary: Le disjoncteur OSRM compte les erreurs propres à une requête (NoSegment, 4xx) et s'ouvre pour tous (F13).
  evidence: Aucun `recordException` ni `ignoreExceptions` dans `OsrmTravelDistance`.
- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-recommandation-hopital/epic-recommandation-hopital-retrospective.md`
  summary: Aucun test ne protège une demande de réservation publiée avant le premier démarrage du registre (F15).
  evidence: `auto-offset-reset: earliest` et `ReservationListenerStarter` sans test ; le défaut corrigé en revue 2.6 pourrait revenir sans alerte.
- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-recommandation-hopital/epic-recommandation-hopital-retrospective.md`
  summary: Les deux consommateurs Kafka valident différemment les événements entrants (F2).
  evidence: `BedReservationListener.parse` exige les attributs CloudEvents ; `StateRecordHandler` ne vérifie que `ce_type` et convertit sans contrôle.
- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-recommandation-hopital/epic-recommandation-hopital-retrospective.md`
  summary: Utilitaires de test dupliqués entre les deux services Java (F1).
  evidence: `support/KafkaTopics`, `support/Contracts` identiques ; `TopicRecords` et `TopicReader` font la même lecture ; module de test partagé = changement de build.
- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-recommandation-hopital/epic-recommandation-hopital-retrospective.md`
  summary: Le jar du générateur OpenAPI est contrôlé par une SHA-1 lue sur le dépôt qui le sert (F16).
  evidence: Détecte une corruption, pas une substitution ; épingler la SHA-256 attendue dans le dépôt.
- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-page-recherche/epic-page-recherche-retrospective.md`
  summary: Jeton de rafraîchissement en sessionStorage sans Content-Security-Policy sur edge ni rotation des jetons dans le realm (S2).
  evidence: Choix consigné par l'ADR `docs/decisions/adr-les-jetons-de-session-de-la-page-restent-dans-le-sessionstorage.md` ; à reprendre par la fondation production-ready.
- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-page-recherche/epic-page-recherche-retrospective.md`
  summary: Liste des spécialités en échec : le formulaire affiche « spécialité requise » au lieu de la cause, sans moyen de réessayer (F4 de la page).
  evidence: `specialty-list.ts` passe en `error` sans relance.
- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-page-recherche/epic-page-recherche-retrospective.md`
  summary: Renouvellement en échec avec Keycloak injoignable : la page renvoie vers Keycloak et l'utilisateur tombe sur une erreur 502/504 d'edge (F5 de la page).
  evidence: `SilentRenewFailed` → `lost()` → `authorize()` sans vérifier que Keycloak répond.
- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-page-recherche/epic-page-recherche-retrospective.md`
  summary: Le drapeau `medhead.reconnecting` peut survivre à un échec réseau après reconnexion et n'est pas effacé à la déconnexion (F6 de la page).
  evidence: Effacé seulement par une réponse de l'API de statut non nul (`session.ts`).
- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-page-recherche/epic-page-recherche-retrospective.md`
  summary: Marge de données E2E fragile : Fred Brooks a 2 lits et la copie locale peut être vide au démarrage (F9 de la page).
  evidence: Non observé sur 12 exécutions ; à réévaluer au premier rouge non compris.
- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-page-recherche/epic-page-recherche-retrospective.md`
  summary: Contrôles E2E étroits : la déconnexion ne vérifie que `authzData`, rien ne vérifie que `?code=&state=` quitte l'URL (V5), et aucun test n'appelle anonymement `GET /api/v1/specialties` (action 3 de la rétrospective du socle, en partie).
  evidence: `tests/e2e/logout.spec.ts`, `tests/e2e/login.ts`, `tests/e2e/smoke.spec.ts`.
- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-page-recherche/epic-page-recherche-retrospective.md`
  summary: Prettier n'est appliqué en CI ni au frontend ni à `tests/e2e/`, qui n'épingle pas prettier (V6).
  evidence: Aucune étape de format dans `ci.yml`.
- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-page-recherche/epic-page-recherche-retrospective.md`
  summary: Divergences de motifs dans le frontend : trois mécanismes de messages, trois accès au navigateur, faux `OidcSecurityService` en double, étapes de recherche E2E copiées, abonnement sans nettoyage dans `SpecialtyList`.
  evidence: Vue agrégée de la rétrospective ; candidat du prochain refactor sweep.

- source_plan: none
  summary: Effacer le résultat ou le refus affiché quand la saisie change, et empêcher « Ma position » d'écraser une saisie faite pendant l'attente (story backlog 3, exigence 2).
  evidence: scindé de la story backlog 3 (« La page corrige les défauts relevés par sa rétrospective ») le 2026-12-15 à la demande de l'utilisateur : cette story ne traite que le mot de passe E2E dans les traces publiées.
- source_plan: none
  summary: Afficher un message d'accès refusé sur un 403 au lieu de « Service indisponible, réessayer. » (story backlog 3, exigence 3).
  evidence: scindé de la story backlog 3 (« La page corrige les défauts relevés par sa rétrospective ») le 2026-12-15 à la demande de l'utilisateur : cette story ne traite que le mot de passe E2E dans les traces publiées.
- source_plan: none
  summary: Tester le câblage de `sessionInterceptor` sur les vrais providers et la réentrée de `lost()` (story backlog 3, exigence 4).
  evidence: scindé de la story backlog 3 (« La page corrige les défauts relevés par sa rétrospective ») le 2026-12-15 à la demande de l'utilisateur : cette story ne traite que le mot de passe E2E dans les traces publiées.
- source_plan: none
  summary: Corriger le commentaire d'`app.config.ts` et le readme sur la règle de l'émetteur, et les totaux de revue des plans 3.1 et 3.2 (story backlog 3, exigence 5).
  evidence: scindé de la story backlog 3 (« La page corrige les défauts relevés par sa rétrospective ») le 2026-12-15 à la demande de l'utilisateur : cette story ne traite que le mot de passe E2E dans les traces publiées.

- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-tenue-en-charge/tickets/story-l-instance-est-chaude-avant-la-premiere-requete-plan.md`
  summary: Au début d'un tir à 200 req/s, la rafale d'arrivées du modèle ouvert sur une instance à JVM froide (2 CPU) fait dépasser les 80 ms à OSRM et ouvre le disjoncteur par cycles : réponses `degraded` pendant environ 70 s, avec des `not-requested` parmi les premières requêtes, alors que l'instance a réussi son préchauffage OSRM et Kafka. Cause des `not-requested` (JVM froide ou chemin d'envoi Kafka sous rafale) non établie.
  evidence: tir du 2026-12-29 (`--ramp-up 30 --hold 120 --rate 200`, dossier `tests/load/results/20261229T202620Z`) : 194 des 200 premières requêtes `degraded` (900 ms environ chacune, arrivées en retard pendant la demande du jeton parties ensemble), `degraded` par vagues de 5 s jusqu'à t + 70 s, puis plus aucune ; palier : 5 824 `degraded` sur 23 794, p99 61 ms. Le même tir à 50 req/s (`20261229T203442Z`) n'en compte aucune. Pistes pour la story 6 : chemin de requête froid (JIT, fils Tomcat, première lecture JWKS) sous rafale, disjoncteur qui compte ces dépassements (F13), départ du modèle ouvert après le setUp dans `recommendation.jmx`.

- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-tenue-en-charge/tickets/story-l-instance-est-chaude-avant-la-premiere-requete-plan.md`
  summary: F17 (rétrospective de epic-recommandation-hopital : premier appel OSRM froid dans une autre zone de l'emprise, repli à vol d'oiseau) reste ouvert, non reproduit : le préchauffage OSRM sur toute l'emprise est en place, mais son effet sur F17 n'est pas prouvé.
  evidence: mesures du 2026-12-29, projet Compose à part de la démo, délais de 80 ms et 50 ms. Ancienne image, cinq démarrages (un premier démarrage, puis quatre redémarrages de `routing-service` et `recommendation-service`), première recommandation près de Thamesmead : jamais `degraded` (F17 non reproduit). Nouvelle image (grille de 6 × 6 sur `bbox.json`, chaque centre vers ses voisines, hors disjoncteur, indicateur `warmUp`), huit redémarrages (quatre de `recommendation-service` seul, quatre avec `routing-service`) : huit fois Plumstead, `degraded: false`, 0,22 à 0,33 s ; préchauffage réussi 2,1 à 2,8 s après le démarrage. `ResilienceTest` (CI, 80 ms) : six premières recommandations dans des zones éloignées, dont Thamesmead, toutes par la route. Sans reproduction du constat sur l'ancienne image, aucune de ces mesures ne prouve la résolution (leçon L2).

- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-tenue-en-charge/tickets/story-l-outbox-du-registre-est-purgee-plan.md`
  summary: Pour la story 6 : le relais de l'outbox de `hospital-registry` plafonne à environ 115–120 lignes/s (lots de 100 toutes les 200 ms, envoi synchrone ligne par ligne avec attente de l'accusé `acks=all`), alors qu'un tir à 200 req/s en produit environ 600/s ; les événements de capacité et de confirmation prennent un retard croissant pendant le tir.
  evidence: tir du 2026-12-29 (`--ramp-up 30 --hold 120 --rate 200`, rétention de purge 1 min, dossier `tests/load/results/20261229T211432Z`), outbox échantillonnée toutes les 15 s : 64 654 lignes non relayées au pic (fin du tir), environ 1 700 relayées par 15 s ensuite, 40 002 encore en attente 3 min après le tir, soit environ 9 min de rattrapage. À 800 req/s, le retard croîtrait d'environ 2 300 lignes/s. La purge (story 4) ne borne que les lignes relayées.

- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-tenue-en-charge/tickets/story-l-outbox-du-registre-est-purgee-plan.md`
  summary: Pour la story 6 : la requête de purge de l'outbox fait un parcours séquentiel suivi d'un tri de toute la table (aucun index sur `published_at`), et non un parcours de la clé primaire qui s'arrêterait tôt ; son coût croît avec la taille de l'outbox.
  evidence: `EXPLAIN (ANALYZE, BUFFERS)` de la sous-requête de sélection pendant le tir `20261229T211432Z` : Seq Scan puis Sort, 9 ms par lot sur environ 64 k lignes (31 Mo), 60 102 lignes écartées par le filtre. Négligeable à cette taille, à remesurer si l'outbox atteint des millions de lignes (800 req/s sans rattrapage du relais). Un index partiel sur `published_at WHERE published_at IS NOT NULL` demanderait une migration `V3`, exclue par la story 4 (« aucun index nouveau »).

- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-tenue-en-charge/tickets/story-le-relais-de-l-outbox-suit-le-debit-d-un-tir-plan.md`
  summary: Pour la story 6 : le consommateur des demandes de réservation de `hospital-registry` (groupe `hospital-registry`, `ack-mode: record`, une transaction par demande) traite environ 400 demandes/s ; à 800 req/s, son retard croît pendant tout le tir et se rattrape ensuite en plusieurs minutes. Confirmations et capacités arrivent d'autant plus tard dans la copie locale.
  evidence: tir du 2027-01-01 (`tests/load/results/20270101T135049Z`, défauts 120 s + 300 s à 800 req/s) : environ 780 lignes d'outbox/s écrites au palier (3 par demande confirmée : confirmation, capacité décrémentée, capacité remise), retard du groupe de 151 339 demandes 2 min 30 s après la fin du tir, nul environ 12 min 30 s après ; le relais de l'outbox suit (moins de 300 lignes en attente à tout instant).

- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-tenue-en-charge/tickets/story-le-registre-traite-les-demandes-de-reservation-au-debit-d-un-tir-plan.md`
  summary: La story 10 de epic-tenue-en-charge a parallélisé le consommateur des demandes de `hospital-registry` (`MEDHEAD_HOSPITAL_REGISTRY_RESERVATIONS_CONCURRENCY`, 6 par défaut ; pool d'écriture `MEDHEAD_HOSPITAL_REGISTRY_DB_WRITE_POOL_SIZE`, 10) sans tenir son critère sur le disque de la machine : aucun tir par défaut sur disque ne montre un retard borné au palier ni un retour à zéro dans la minute (sur tmpfs, il l'est : voir « Traités »). Le goulot mesuré est la latence des `fsync` du WAL de PostgreSQL sur le disque de la machine des mesures, pas le code du consommateur.
  evidence: mesures du 2027-01-01 (plan de la story 10, Implementation Notes) : tir « avant » `tests/load/results/20270101T154553Z`, retard 210 558 à la fin du tir ; tir « après » `tests/load/results/20270101T161239Z` invalide (instance mesurée saturée, production arrêtée à 16:17:15, palier incomplet), retard jusqu'à 60 724 puis 0 une fois la production arrêtée. Tirs « après » 2 et 3, disque libéré (22 Go libres) : `20270101T173929Z` (palier complet, 781,8 req/s, 39 % d'erreurs, instance à 1 024 Mio), retard jusqu'à 102 402, encore 806 à 7 min 42 s après la fin ; `20270101T175833Z` (palier incomplet, 66 % d'erreurs), retard jusqu'à 65 827, 0 à 3 min 7 s après la fin, production arrêtée 4 min avant. Pendant le rattrapage : `WALWrite` ×6 derrière `WalSync`, pression d'E/S « full » 48 %, même avec le disque libéré. Rejeu de 122 081 demandes sans tir : 1 consommateur 363/s en moyenne, 6 consommateurs 324/s en moyenne avec pointes à 971/s et blocages de 15 à 45 s ; transactions en `WALWrite` derrière un `WalSync` de plus de 20 s, pression d'E/S « full » jusqu'à 68 %, ~3,7 Ko de WAL par demande ; SSD SATA de 120 Go (plein à 95–99 % lors des premières mesures, 79–84 % lors des tirs 2 et 3). À reprendre sur une machine au disque non saturé (ou avec `commit_delay`, moins d'index aléatoires sur `outbox` et `processed_event`, hors périmètre de la story 10) ; vérifier aussi qu'un registre plus rapide n'aggrave pas la pression d'E/S subie par l'instance mesurée pendant le tir.

- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-tenue-en-charge/tickets/story-l-instance-tient-800-requetes-par-seconde-sous-200-ms-plan.md`
  summary: Début du tir (R3, critère 4 de la story 6) : depuis le client OSRM de la story 6, les 1 000 premières requêtes d'un tir par défaut n'ont plus aucune réponse `degraded`, mais leurs `not-requested` dépassent encore 1 % sur deux tirs sur cinq (accusé Kafka au-delà de 50 ms pendant la montée, machine saturée). Remplace l'entrée « rafale du début de tir » de la story 3 pour la part `not-requested`.
  evidence: tirs par défaut du 2027-01-02 (tmpfs, 300 fils, démo arrêtée) : `20270102T083630Z` 0 `degraded` / 0 `not-requested` ; `20270102T084907Z` 0 / 16 ; `20270102T090142Z` 0 / 0 ; tirs finaux `20270102T091536Z` 0 / 18 et `20270102T093137Z` 0 / 1. Avant le client (tir de référence de la story 9, `20270101T224540Z`) : 2 / 0 ; tir court sur `develop` (`20270102T080415Z`, montée de 60 s) : 450 / 1, contre 0 / 22 et 0 / 24 après. Cause des `not-requested` : la même que celle du palier (CPU de la machine, pression CPU « some » de 66 à 73 %), voir `tests/load/rapport-final/synthese.md`.

- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-tenue-en-charge/tickets/story-l-instance-tient-800-requetes-par-seconde-sous-200-ms-plan.md`
  summary: F13 reste ouvert : la story 6 n'a pas changé le réglage du disjoncteur OSRM (la mesure ne le mettait pas en cause), donc les erreurs propres à une requête (`NoSegment`, 4xx, désormais enregistrées `error` avec le seul code HTTP) comptent toujours.
  evidence: tirs par défaut du 2027-01-02 : `error` 1 à 9 appels par palier de 300 s contre 1 646 à 2 303 `timeout` ; les 62 à 65 ouvertures par tir viennent des délais dépassés, pas des erreurs de requête. Aucun `recordException` ni `ignoreExceptions` dans `OsrmTravelDistance` (inchangé).

- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-tenue-en-charge/tickets/story-l-instance-tient-800-requetes-par-seconde-sous-200-ms-plan.md`
  summary: F17 reste ouvert au sens de la leçon L2 (constat jamais reproduit sur l'ancienne image), mais aucun indice sous charge : au début de chaque tir par défaut, positions tirées sur toute l'emprise dès la readiness, aucune réponse `degraded` parmi les 1 000 premières requêtes.
  evidence: cinq tirs par défaut du 2027-01-02 (dossiers dans l'entrée « Début du tir » ci-dessus) : 0 `degraded` sur 5 000 premières requêtes ; tir de référence de la story 9 : 2 sur 1 000 (délais dépassés sous la montée, avant le client à délai unique).

- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-tenue-en-charge/tickets/story-l-instance-tient-800-requetes-par-seconde-sous-200-ms-plan.md`
  summary: Les relevés qui fondent le diagnostic de la story 6 (retard du groupe `hospital-registry` et outbox toutes les 15 s, PSI et `cpu.stat` des conteneurs, sonde `curl` d'OSRM dans `routing-service`) ont été faits par des scripts locaux, hors dépôt. Un tir sur une autre machine ne peut pas les rejouer tels quels : les verser sous `tests/load/` (option de `run.sh` ou script à part), en gardant leur coût (~0,2 CPU pour `kafka-consumer-groups.sh` toutes les 15 s) hors de l'instance mesurée.
  evidence: plan de la story 6, Implementation Notes (« script local, hors dépôt ») ; revue approfondie du 2027-01-02.

- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-tenue-en-charge/tickets/story-l-instance-tient-800-requetes-par-seconde-sous-200-ms-plan.md`
  summary: L'attente d'une place du client OSRM (`MAX_CONCURRENT_CALLS` = 32) est comptée `timeout` et compte pour le disjoncteur, comme un délai d'OSRM. Jamais saturée aux tirs de la story 6 (~45 à 60 appels/s émis), mais rien ne le mesure : une file locale se lirait comme une lenteur d'OSRM et pourrait ouvrir le disjoncteur. À distinguer (compteur d'attentes ou issue à part, AD-15) si un tir sur une machine plus puissante émet beaucoup plus d'appels.
  evidence: `OsrmTravelDistance.send` (`tryAcquire` dans la limite du délai) ; revue approfondie du 2027-01-02.
- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-tenue-en-charge/tickets/story-l-instance-tient-800-requetes-par-seconde-sous-200-ms-plan.md`
  summary: Pour la fondation production-ready : R8 (p99 < 200 ms à 800 req/s, moins de 1 % d'erreurs, aucune `degraded`, moins de 1 % de `not-requested`) n'est pas prouvé. epic-tenue-en-charge l'a renégocié en mesure honnête (décision utilisateur du 2027-01-02) : critère tenu jusqu'à 200 req/s sur un poste à 4 CPU partagés par JMeter, l'instance et toute la pile. Rejouer `tests/load/run.sh` (deux tirs par défaut) sur une machine où l'instance obtient réellement ses 2 CPU (plus de cœurs, ou JMeter et l'observabilité sur une autre machine), avec les relevés de retard et d'outbox.
  evidence: `tests/load/rapport-final/synthese.md` (tirs `20270102T091536Z` et `20270102T093137Z`) ; Notes de epic-tenue-en-charge, décision du 2027-01-02.


## Traités

Résolution des entrées ci-dessus (les entrées d'origine ne sont pas modifiées).

- entry: « Pour la story 1.6, exiger les checks `Tests Java` et `Tests Angular` … » (source : story 1.2)
  resolution: traité par la story 1.6 — le ruleset `gitflow-main-develop` exige `Tests Java` et `Tests Angular` directement, en plus des checks d'images.
  resolved_by: `_bmad-output/initiative-medhead-poc/tickets/epic-socle-plateforme/tickets/story-main-et-develop-n-acceptent-que-des-pr-a-ci-verte-plan.md` ; constaté dans `story-refactor-sweep-plan.md`
- entry: « Épingler la version du frontend BuildKit … » (source : story 1.4)
  resolution: traité — `# syntax=docker/dockerfile:1.29.0` dans les quatre Dockerfile, version résolue par BuildKit.
  resolved_by: `_bmad-output/initiative-medhead-poc/tickets/epic-socle-plateforme/tickets/story-refactor-sweep-plan.md`
- entry: « Préchauffer le client OSRM avant que recommendation-service se déclare prêt … » (source : story 2.2)
  resolution: traité par la story 2.7 — `OsrmWarmUp` appelle OSRM hors disjoncteur jusqu'à deux réponses dans le délai (5 s au plus) avant la readiness ; `ResilienceTest` vérifie la première recommandation par la route avec le délai réel de 80 ms.
  resolved_by: `_bmad-output/initiative-medhead-poc/tickets/epic-recommandation-hopital/tickets/story-l-api-repond-dans-le-delai-quand-osrm-ou-kafka-est-coupe-plan.md`
- entry: « `POST /api/v1/recommendations` depuis la copie locale alimentée par Kafka … » (source : story 2.1)
  resolution: traité — repris comme story 9 (2.9) de epic-recommandation-hopital, livrée.
  resolved_by: `_bmad-output/initiative-medhead-poc/tickets/epic-recommandation-hopital/tickets/story-post-api-v1-recommendations-renvoie-fred-brooks-depuis-la-co-plan.md` ; constaté dans `_bmad-output/initiative-medhead-poc/tickets/epic-recommandation-hopital/tickets/story-refactor-sweep-plan.md`
- entry: « Rendre les builds Docker des services Java insensibles aux refus de Maven Central (429) … » (source : story 2.2)
  resolution: traité — distribution Maven du wrapper téléchargée dans sa propre couche (`MAVEN_USER_HOME`, hors du cache de montage), avant les POM, avec réessais espacés ; `dependency:go-offline` réessayé. La couche n'évite le téléchargement que si le cache de couches (`type=gha`) est disponible ; sinon (première exécution de push d'une branche neuve), seuls les réessais protègent.
  resolved_by: `_bmad-output/initiative-medhead-poc/tickets/epic-recommandation-hopital/tickets/story-refactor-sweep-plan.md`
- entry: « Le job Tests Angular échoue en 429 quand le cache du générateur OpenAPI est absent … » (source : story 2.8)
  resolution: traité — étape de téléchargement par `curl` quand le cache manque, version lue dans `frontend/openapitools.json` : Maven Central avec réessais, puis repli sur le miroir officiel de Google, somme SHA-1 contrôlée.
  resolved_by: `_bmad-output/initiative-medhead-poc/tickets/epic-recommandation-hopital/tickets/story-refactor-sweep-plan.md`
- entry: « La première demande de réservation après un démarrage dépasse les 50 ms … » (source : story 2.5)
  resolution: remplacé par l'entrée de la story 2.7 (« Le premier envoi Kafka après un démarrage … »), qui le reporte à l'epic tenue en charge.
  resolved_by: `_bmad-output/initiative-medhead-poc/tickets/epic-recommandation-hopital/tickets/story-refactor-sweep-plan.md`
- entry: « L'étape Cucumber « les hôpitaux du jeu » doit attendre l'application des versions … » (source : story 2.9)
  resolution: reporté explicitement — sans effet tant que la suite Cucumber de recommendation-service ne tourne pas avec le registre (aucun lit consommé) ; à reprendre avec les parcours E2E de l'epic page de recherche, qui rechargent le jeu (AD-17).
  resolved_by: `_bmad-output/initiative-medhead-poc/tickets/epic-recommandation-hopital/tickets/story-refactor-sweep-plan.md`
- entry: « Le premier envoi Kafka après un démarrage de recommendation-service répond encore parfois `not-requested` … » (source : story 2.7)
  resolution: reporté explicitement à l'epic tenue en charge, qui mesure le chemin d'envoi sous charge ; sans message factice sur le topic des demandes.
  resolved_by: `_bmad-output/initiative-medhead-poc/tickets/epic-recommandation-hopital/tickets/story-refactor-sweep-plan.md`
- entry: « Réserver le client Keycloak `medhead-load-test` … au profil `load` » (source : story 2.4)
  resolution: reporté explicitement à l'epic tenue en charge, qui crée le profil `load`.
  resolved_by: `_bmad-output/initiative-medhead-poc/tickets/epic-recommandation-hopital/tickets/story-refactor-sweep-plan.md`

- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-recommandation-hopital/tickets/story-post-api-v1-recommendations-renvoie-fred-brooks-a-partir-des-plan.md`
  summary: `POST /api/v1/recommendations` depuis la copie locale alimentée par Kafka, avec le scénario Cucumber Fred Brooks.
  evidence: plan de la story 2.1 d'environ 3 000 tokens ; l'utilisateur a choisi de scinder le 2026-12-07 ; repris comme story 9 de epic-recommandation-hopital.

- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-recommandation-hopital/tickets/story-post-api-v1-recommendations-renvoie-fred-brooks-depuis-la-co-plan.md`
  summary: L'étape Cucumber « les hôpitaux du jeu » doit attendre l'application des versions qu'elle vient de publier, pas seulement la présence des hôpitaux.
  evidence: `RecommandationSteps.lesHopitauxDuJeu` attend la présence des trois hôpitaux, déjà présents dès le second scénario ; sans effet tant que les données sont identiques, mais nécessaire quand un scénario consomme un lit et recharge le jeu (AD-17, story 5).

- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-recommandation-hopital/tickets/story-les-distances-routieres-departagent-les-candidats-via-osrm-plan.md`
  summary: Préchauffer le client OSRM avant que recommendation-service se déclare prêt, pour que la première recommandation après un démarrage ne retombe pas sur le vol d'oiseau.
  evidence: Après `docker compose up`, le premier appel a dépassé les 80 ms (ResourceAccessException, `degraded: true`) ; les cinq suivants ont répondu par la route en 10 à 50 ms. Relève de la story 7 (délai OSRM et disjoncteur).

- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-recommandation-hopital/tickets/story-les-distances-routieres-departagent-les-candidats-via-osrm-plan.md`
  summary: Rendre les builds Docker des services Java insensibles aux refus de Maven Central (429) lors du téléchargement de la distribution Maven par le wrapper.
  evidence: Exécution 47837188932, job « Image hospital-registry » : `HTTP 429` sur `apache-maven-3.9.16-bin.zip` pendant `dependency:go-offline` ; le cache de montage `/root/.m2` de BuildKit n'est pas conservé entre exécutions GitHub Actions (seules les couches le sont via `type=gha`). Pistes : couche dédiée qui télécharge le wrapper avant les POM, ou réessais.

- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-recommandation-hopital/tickets/story-seul-un-appelant-authentifie-obtient-une-recommandation-plan.md`
  summary: Réserver le client Keycloak `medhead-load-test` (et son secret obligatoire) au profil `load`, comme le dit AD-10, ou amender AD-10.
  evidence: Le realm versionné importe `medhead-load-test` dans le profil `app`, et le readme s'en sert pour les démonstrations en ligne de commande ; le plan approuvé de la story 2.4 listait les deux clients, sans tracer l'écart avec AD-10 (« profil load seulement »). À trancher avec epic-tenue-en-charge, qui crée le profil `load`.

- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-recommandation-hopital/tickets/story-chaque-recommandation-publie-sa-demande-de-reservation-de-li-plan.md`
  summary: La première demande de réservation après un démarrage dépasse les 50 ms et répond `not-requested` alors que l'événement est livré ; préchauffer aussi le chemin d'envoi (story 7, avec le préchauffage OSRM).
  evidence: PoC du 2026-12-07 : première recommandation `not-requested` (TimeoutException, 0,41 s de réponse, OSRM froid compris) mais son événement est bien dans le topic ; les suivantes `requested` en 28 à 77 ms. Le préchauffage des métadonnées et l'identifiant de producteur étaient déjà en place (journaux) : reste le premier envoi à froid. Compromis d'AD-5 (la confirmation fait foi), mais réponse trompeuse à chaque redémarrage.

- source_plan: `_bmad-output/initiative-medhead-poc/tickets/epic-recommandation-hopital/tickets/story-l-api-repond-dans-le-delai-quand-osrm-ou-kafka-est-coupe-plan.md`
  summary: Le premier envoi Kafka après un démarrage de recommendation-service répond encore parfois `not-requested` (envoi à froid au-delà de 50 ms) ; à traiter avec la mesure de charge (epic tenue en charge), sans message factice sur le topic des demandes.
  evidence: PoC du 2026-12-14, quatre redémarrages : première recommandation `not-requested` une fois (0,61 s de réponse), `requested` les trois autres ; le préchauffage des métadonnées (`partitionsFor`) ne couvre pas la première connexion au broker leader ni le premier envoi. La story 2.7 interdit un message factice de préchauffage (plan, Never).
- entry: « Les builds Docker des services Java échouent encore quand Maven Central refuse une dépendance … » (source : story 2.10)
  resolution: traité par la story backlog 1 — `.mvn/settings.xml`, chargé par `.mvn/maven.config` pour tout `./mvnw` (tests Java, builds Docker, postes) : chaque dépendance et chaque plugin sont demandés à Maven Central, puis au miroir officiel de Google ; aucun réessai sur Maven Central, sommes de contrôle strictes. Vérifié avec un faux Maven Central qui renvoie 429 à tout. Reste sans repli dans les builds Docker : le téléchargement de la distribution Maven par le wrapper (entrée ouverte ci-dessus).
  resolved_by: `_bmad-output/backlog/story-les-builds-maven-resistent-aux-refus-de-maven-central-plan.md`
- entry: « Dans les builds Docker des services Java, la distribution Maven reste téléchargée depuis Maven Central seul … » (source : story backlog 1)
  resolution: traité par la story backlog 2 — `.mvn/wrapper/download-maven.sh` (Maven Central puis le miroir officiel de Google, copie renommée sous le dossier attendu par `./mvnw`), appelé par le job Tests Java et la couche wrapper des deux Dockerfiles Java. Vérifié avec un faux Maven Central qui renvoie 429 à tout.
  resolved_by: `_bmad-output/backlog/story-maven-lui-meme-se-telecharge-malgre-les-refus-de-maven-central-plan.md`
- entry: « Retour de connexion en échec : l'URL garde peut-être ?code=&state= … » (source : story 3.1, champ `deferred` du plan)
  resolution: traité par la story 3.5 — défaut réel ; paramètres du retour retirés de l'URL, « Connexion impossible » et « Réessayer », sans rejeu au rechargement ni boucle.
  resolved_by: `_bmad-output/initiative-medhead-poc/tickets/epic-page-recherche/tickets/story-la-session-suit-la-vie-du-jeton-plan.md` ; constaté dans `_bmad-output/initiative-medhead-poc/tickets/epic-page-recherche/tickets/story-refactor-sweep-plan.md`
- entry: « Keycloak injoignable au moment d'authorize() … » (source : story 3.1, champ `deferred` du plan)
  resolution: traité par la story 3.5 — défaut réel (la page restait sur « Connexion… ») ; l'événement `ConfigLoadingFailed` affiche « Connexion impossible ».
  resolved_by: `_bmad-output/initiative-medhead-poc/tickets/epic-page-recherche/tickets/story-la-session-suit-la-vie-du-jeton-plan.md` ; constaté dans `_bmad-output/initiative-medhead-poc/tickets/epic-page-recherche/tickets/story-refactor-sweep-plan.md`
- entry: « L'étape Cucumber « les hôpitaux du jeu » doit attendre l'application des versions … » (source : story 2.9, reportée par le refactor sweep de l'epic recommandation)
  resolution: reporté à nouveau — les parcours E2E de l'epic page de recherche partent d'une pile neuve à chaque exécution et ne rechargent pas le jeu ; la suite Cucumber de recommendation-service ne tourne toujours pas avec le registre. À reprendre si cette suite est branchée sur le registre.
  resolved_by: `_bmad-output/initiative-medhead-poc/tickets/epic-page-recherche/tickets/story-refactor-sweep-plan.md`
- entry: « Le premier envoi Kafka après un démarrage de recommendation-service répond encore parfois `not-requested` … » (source : story 2.7, reporté à l'epic tenue en charge)
  resolution: traité au démarrage seulement, par la story 3 de epic-tenue-en-charge — `KafkaWarmUp` fait avant la readiness un envoi accusé sur le topic dédié `medhead.recommendation-service.warm-up.v1` (lu par personne, rétention 1 heure), aucun message sur le topic des demandes ; délai d'accusé de 50 ms inchangé. Mesure du 2026-12-29 : le premier envoi de préchauffage prend 1,0 à 1,9 s après le démarrage de Spring (au-delà des 50 ms, ce que la première recommandation payait) ; ancienne image, quatre redémarrages : une première recommandation `not-requested` ; nouvelle image, huit redémarrages : huit `requested`. Tir `--ramp-up 30 --hold 120 --rate 50` : 200 premières requêtes toutes nominales (contre 23 `not-requested` et 5 `degraded`, dont une les deux, au tir identique sur l'ancienne image, `20261229T190441Z`), 4 `not-requested` sur les 1 000 premières, à t + 20 s, sous charge et non au démarrage. Tir `--ramp-up 30 --hold 120 --rate 200` (`20261229T202620Z`) : 6 `not-requested` parmi les 200 premières requêtes (194 non nominales au total, `degraded` surtout) ; sous forte charge, ces `not-requested` du début de tir relèvent de l'entrée ouverte de la story 6 sur la rafale du début de tir, dont la cause (JVM ou Kafka) n'est pas établie. `ResilienceTest` : premières recommandations `requested`, topic des demandes limité aux messages des recommandations.
  resolved_by: `_bmad-output/initiative-medhead-poc/tickets/epic-tenue-en-charge/tickets/story-l-instance-est-chaude-avant-la-premiere-requete-plan.md`
- entry: « Pour la story 6 : le relais de l'outbox de `hospital-registry` plafonne à environ 115–120 lignes/s … » (source : story 4 de epic-tenue-en-charge)
  resolution: traité par la story 8 de epic-tenue-en-charge — lot envoyé sans attente unitaire, accusés attendus ensemble (`send-timeout`, 5 s), préfixe accusé marqué en une instruction, lots pleins enchaînés (2 s au plus par cycle) ; lot par défaut 1 000 (`MEDHEAD_HOSPITAL_REGISTRY_OUTBOX_BATCH_SIZE`). Mesures du 2027-01-01 : vidage des 4 006 lignes des jeux au démarrage en 35 s avant (114 lignes/s), en moins de 15 s après (limité par l'import) ; sonde de 100 000 lignes : 6 000 lignes/s par lots de 100, 10 000 à 19 000 par lots de 250 à 5 000 (1 000 retenu). Tir par défaut à 800 req/s (`tests/load/results/20270101T135049Z`) : au plus 129 lignes en attente au palier, 285 pendant le rattrapage du consommateur des demandes (jusqu'à 1 270 lignes/s relayées), 0 dans les 15 s qui suivent la dernière écriture ; p99 du délai d'écriture à relais 0,21 s.
  resolved_by: `_bmad-output/initiative-medhead-poc/tickets/epic-tenue-en-charge/tickets/story-le-relais-de-l-outbox-suit-le-debit-d-un-tir-plan.md`
- entry: « Pour la story 6 : la requête de purge de l'outbox fait un parcours séquentiel suivi d'un tri de toute la table … » (source : story 4 de epic-tenue-en-charge)
  resolution: traité par la story 8 de epic-tenue-en-charge — migration `V3` : index partiel `outbox_published ON outbox (published_at, sequence) WHERE published_at IS NOT NULL` ; la purge sélectionne `ORDER BY published_at, sequence` (les plus anciennement relayées d'abord), car avec l'index sur `sequence` seul, prévu au plan, PostgreSQL gardait Seq Scan puis Sort sur une outbox de 300 000 lignes (`OutboxPurgeTest`). Après le tir du 2027-01-01 (423 910 lignes, 181 Mo) : Index Only Scan, 2,1 ms pour un lot plein de 10 000, 0,05 ms sans ligne expirée (contre 4,1 ms par la clé primaire avec l'ancien ordre).
  resolved_by: `_bmad-output/initiative-medhead-poc/tickets/epic-tenue-en-charge/tickets/story-le-relais-de-l-outbox-suit-le-debit-d-un-tir-plan.md`
- entry: « Pour la story 6 : le consommateur des demandes de réservation de `hospital-registry` … traite environ 400 demandes/s … » (source : story 8 de epic-tenue-en-charge)
  resolution: traité par la story 10 de epic-tenue-en-charge, avec réserve — listener à 6 consommateurs (`MEDHEAD_HOSPITAL_REGISTRY_RESERVATIONS_CONCURRENCY`), pool d'écriture à 10. Sur le disque de la machine, le critère n'est pas tenu (voir l'entrée ouverte de la story 10 : `fsync` du WAL). PostgreSQL et Kafka en tmpfs (`tests/load/results/20270101T185124Z`) : retard plafonné vers 20 000 au palier, 0 moins de 30 s après la dernière demande produite, outbox à 0 ; mais demande produite à ~600 req/s seulement (instance mesurée limitée par le CPU de la machine, 99,5 % de `degraded`). Critère jugé tenu par l'utilisateur sous cette réserve, à revoir au tir de référence de la story 9.
  resolved_by: `_bmad-output/initiative-medhead-poc/tickets/epic-tenue-en-charge/tickets/story-le-registre-traite-les-demandes-de-reservation-au-debit-d-un-tir-plan.md`
- entry: « Au début d'un tir à 200 req/s, la rafale d'arrivées du modèle ouvert sur une instance à JVM froide (2 CPU) fait dépasser les 80 ms à OSRM … » (source : story 3 de epic-tenue-en-charge)
  resolution: part `degraded` traitée par la story 6 de epic-tenue-en-charge — client OSRM à délai unique de 80 ms sur tout l'appel, HTTP/1.1, connexions réutilisées et bornées (les délais dépassés ne coûtent plus ~2 × 80 ms et n'ouvrent plus le disjoncteur en boucle au début du tir) ; modèle de charge à fils fixes et connexions réutilisées depuis la story 9 (plus de rafale d'arrivées parties ensemble). Cinq tirs par défaut : 0 `degraded` parmi les 1 000 premières requêtes. La part `not-requested` reste ouverte (nouvelle entrée de la story 6, « Début du tir »).
  resolved_by: `_bmad-output/initiative-medhead-poc/tickets/epic-tenue-en-charge/tickets/story-l-instance-tient-800-requetes-par-seconde-sous-200-ms-plan.md`
- entry: réserve de la story 10 (« demande produite à ~600 req/s seulement », résolution ci-dessus de l'entrée « le consommateur des demandes de réservation de `hospital-registry` … traite environ 400 demandes/s … »)
  resolution: réserve levée en tmpfs par la story 6 de epic-tenue-en-charge — deux tirs par défaut à 800 req/s servies (799,9 et 802,2 req/s servies, dont ~94 % publient leur demande, le reste `not-requested`), retard du groupe `hospital-registry` relevé toutes les 15 s : au plus 1 301 (`20270102T091536Z`) et 1 194 (`20270102T093137Z`) pendant le tir, 0 au premier relevé après la fin de JMeter (moins de 15 s) et jusqu'à 5 min après ; lignes d'outbox non relayées au plus 600 et 714, 0 au même moment. Sur le disque de la machine, l'entrée ouverte de la story 10 reste ouverte (non remesurée).
  resolved_by: `_bmad-output/initiative-medhead-poc/tickets/epic-tenue-en-charge/tickets/story-l-instance-tient-800-requetes-par-seconde-sous-200-ms-plan.md`
