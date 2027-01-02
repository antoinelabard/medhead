# Synthèse du tir final — story 6 de epic-tenue-en-charge (2027-01-02)

**Critère non tenu.** Sur les deux tirs finaux par défaut (montée de 120 s, palier de 300 s à 800 req/s, 300 fils), l'instance mesurée (2 CPU, 1 Go) sert bien 800 req/s sans erreur HTTP, mais le palier compte 94 à 95 % de réponses `degraded`, 5,7 à 6,2 % de `not-requested` et un p99 de 385 à 457 ms. Le goulot mesuré est le CPU de la machine de mesure, pas OSRM ni le code de l'instance. Le plus haut débit mesuré qui tient le critère est 200 req/s (tir court) ; à 300 et 400 req/s, il n'est manqué que d'une et de six réponses `degraded` (p99 33 et 132 ms, aucun `not-requested`). L'epic n'est pas déclaré fini : la suite revient à l'utilisateur.

Fichiers de ce dossier :
- `statistics.json` : statistiques par libellé du palier du dernier tir (`tests/load/results/20270102T093137Z`, non versionné), tirées du rapport JMeter ;
- `run.txt` : configuration de ce tir (commit, arguments, stockage, limites de l'instance, machine, conteneurs actifs, occupation des tmpfs) ;
- `statistics-tir1.json` et `run-tir1.txt` : les mêmes fichiers pour le premier tir final (`tests/load/results/20270102T091536Z`) ;
- cette synthèse.

## Configuration mesurée

Code de `develop` au commit `d6c2e26` plus les changements de la story 6 (voir `run.txt` : « modifications locales » ; ce sont ceux de la PR de la story 6, hors renforcement des tests et ajustements de la revue, sans effet sur le chemin mesuré) :
- client OSRM : délai unique de 80 ms sur tout l'appel (connexion, en-têtes et corps), HTTP/1.1 explicite, connexions réutilisées, 32 appels simultanés au plus ;
- JVM : `-XX:MaxRAMPercentage=50` (tas de 512 Mio au plus, au lieu de 75 %) ;
- producteur Kafka : `linger.ms` 5 (au lieu de 0), `acks=all`, idempotence et délai d'accusé de 50 ms inchangés ;
- inchangés : cinq candidats, délai OSRM de 80 ms, disjoncteur et ses réglages (AD-8), OSRM en MLD (image `medhead-osrm-data:2026-12-14.1`), limites de l'instance.

Conditions : PostgreSQL et Kafka en tmpfs (story 11), pile de démonstration arrêtée, 4 CPU et 15,5 Gio, instance `cpus 2, mem_limit 1.00 Gio`. Pendant les deux tirs finaux, le retard du groupe `hospital-registry` (`kafka-consumer-groups.sh --describe` dans le conteneur Kafka) et les lignes d'outbox non relayées (`psql` dans le conteneur PostgreSQL) ont été relevés toutes les 15 s, pendant le tir et 5 min après. Ce relevé n'est pas gratuit : chaque appel de `kafka-consumer-groups.sh` lance une JVM qui consomme ~3,3 s de CPU (mesuré : 2,3 à 3,9 s), soit ~0,2 CPU en continu sur une machine déjà saturée.

## Les deux tirs finaux

| Palier (300 s) | Tir final 1 (`20270102T091536Z`) | Tir final 2 (`20270102T093137Z`, rapport versionné) |
|---|---|---|
| Requêtes, débit | 239 579, 802,2 req/s | 239 181, 799,9 req/s |
| p95 / p99 (Total) | 184 / 385 ms | 324 / 457 ms |
| Erreurs HTTP | 0,00 % | 0,00 % |
| `degraded` | 226 139 (94,39 %) | 227 910 (95,29 %) |
| `not-requested` | 14 804 (6,18 %) | 13 652 (5,71 %) |
| Nominales (`recommendation`), p95 / p99 | 13 081, 466 / 624 ms | 10 813, 487 / 606 ms |
| 1 000 premières requêtes : `degraded` / `not-requested` | 0 / 18 (1,8 %) | 0 / 1 (0,1 %) |
| Instance tuée ou redémarrée | non (mémoire anonyme ≤ 727 Mio) | non (≤ 733 Mio) |
| Verdict de `run.sh` | NON tenu : p99, `degraded`, `not-requested` | NON tenu : p99, `degraded`, `not-requested` |

Critère par critère (story 6) :
- p99 < 200 ms et erreurs < 1 % : erreurs tenues (0 %), p99 non tenu sur les deux tirs ;
- aucune `degraded` et `not-requested` < 1 % : non tenu sur les deux tirs ;
- 1 000 premières requêtes sans `degraded` : tenu sur les deux tirs (aucune) ; `not-requested` < 1 % tenu sur le tir 2 seulement (1,8 % au tir 1) ;
- instance ni tuée ni redémarrée : tenu.

Le même code, tiré juste avant sans relevé du retard toutes les 15 s (`20270102T090142Z`), donnait p99 203 ms, 93,35 % de `degraded`, 3,25 % de `not-requested` : les tirs finaux sont un peu moins bons, dans le sens attendu de la charge ajoutée par le relevé, sans changer le verdict.

## Arriéré de l'outbox et retard du registre (réserve de la story 10)

Pendant les deux tirs finaux, la demande produite suit le débit servi (~800 demandes par seconde : chaque recommandation publie sa demande, même `not-requested`, le producteur la garde jusqu'à `delivery.timeout.ms`) :
- retard du groupe `hospital-registry` : au plus 1 301 (tir 1) et 1 194 (tir 2), sans croissance au fil du palier, 0 au premier relevé après la fin de JMeter (moins de 15 s) et jusqu'à 5 min après ;
- lignes d'outbox non relayées : au plus 600 (tir 1) et 714 (tir 2), 0 au même moment.

La réserve de la story 10 (demande à ~600 req/s seulement lors de son tir en tmpfs) est levée : en tmpfs, le registre et le relais suivent 800 demandes par seconde. Sur le disque de la machine (SSD SATA, `fsync` du WAL), rien n'a été remesuré.

## Goulot

Le CPU de la machine. Constats (tirs par défaut du 2027-01-02) :
- la machine est saturée au palier : somme des conteneurs 290 à 430 % sur 400 % (médiane 328 à 364 %), pression CPU de la machine (`/proc/pressure/cpu`, « some » sur 10 s) 66 à 73 % en moyenne, charge moyenne jusqu'à 16 pour 4 CPU ;
- l'instance attend un CPU sans atteindre son quota : elle consomme ~1,1 CPU sur ses 2 (`process_cpu_usage` moyen 0,54 à 0,58 sur les tirs finaux, 0,56 à 0,58 sur les tirs de leviers), n'est presque jamais bridée par son quota (`nr_throttled` : 54 périodes sur tout un tir), mais ses tâches attendent un CPU la moitié du temps (`cpu.pressure` de son cgroup, « some » : 46 à 51 %). Quand tous les conteneurs veulent du CPU, le noyau partage les 4 CPU entre eux ; l'instance n'en obtient pas 2 ;
- OSRM n'est pas le goulot : 200 appels `table` (1 source, 5 destinations) par `curl` dans le conteneur `routing-service`, au milieu du palier : p50 3,7 à 4,3 ms, p99 11 à 17 ms (2,3 à 3,0 ms au repos). À 300 et 400 req/s, les appels de l'instance ont une médiane de 3 ms ;
- à 800 req/s, l'instance, elle, voit les appels OSRM réussis à une médiane de 48 à 65 ms, et les délais dépassés se déclenchent en moyenne à 115 à 152 ms pour une échéance de 80 ms : le fil qui attend la réponse reprend la main avec des dizaines de millisecondes de retard. Un tiers à la moitié des appels émis dépassent 80 ms, le disjoncteur s'ouvre 62 à 65 fois par tir et refuse 93 à 95 % des appels : d'où les réponses `degraded` ;
- même cause pour `not-requested` : l'accusé Kafka arrive après 50 ms parce que le fil d'envoi du producteur et le broker attendent eux aussi un CPU ;
- les réponses `degraded` sont les moins coûteuses (pas d'appel OSRM) : à 800 req/s, l'instance tient la cadence en passant au vol d'oiseau. Les réponses nominales, qui attendent OSRM puis Kafka, ont un p99 de 600 ms et plus.

Leviers de la story, dans l'ordre du plan (détail dans les Implementation Notes du plan de la story) : client OSRM gardé (délais à ~120 ms au lieu de ~165 ms, nominales doublées, début du tir sans `degraded`), disjoncteur non modifié (il réagit à des dépassements réels), tas à 50 % gardé (conteneur à ~735 Mio au lieu de ~970 Mio sur 1 024), `linger.ms` 5 gardé (`not-requested` de 3,8 à 3,25 %, CPU de la machine en baisse), OSRM non modifié (ni fils, ni ressources, ni CH : **MLD reste**, car sa latence propre reste sous 20 ms au p99 pendant le palier et son CPU ne borne pas le tir).

## Débit tenu

Tirs courts (montée de 60 s, palier de 120 s), même code, sans relevé du retard :

| Débit visé | Dossier | Débit servi | p95 / p99 | `degraded` | `not-requested` | Verdict |
|---|---|---|---|---|---|---|
| 200 req/s | `20270102T101035Z` | 201,0 req/s | 14 / 23 ms | 0 sur 23 918 | 0 | **tenu** |
| 300 req/s | `20270102T095736Z` | 300,5 req/s | 20 / 33 ms | 1 sur 35 768 | 0 | NON tenu : 1 `degraded` |
| 400 req/s | `20270102T094827Z` | 396,3 req/s | 33 / 132 ms | 6 sur 47 162 | 0 | NON tenu : 6 `degraded` |
| 600 req/s | `20270102T100347Z` | 601,1 req/s | 61 / 164 ms | 36 133 (50,5 %) | 284 (0,40 %) | NON tenu : `degraded` |
| 800 req/s (défaut) | `20270102T093137Z` | 799,9 req/s | 324 / 457 ms | 95,29 % | 5,71 % | NON tenu |

Débit le plus haut tenu dans le critère : **200 req/s** (tir court, palier de 120 s, un seul tir). À 300 et 400 req/s, p99, erreurs et `not-requested` tiennent largement, mais une et six réponses `degraded` (un appel OSRM au-delà de 80 ms, disjoncteur jamais ouvert au palier) suffisent à manquer le « aucune `degraded` » strict. Entre 400 et 600 req/s, l'instance bascule : à 600 req/s, la moitié des réponses sont `degraded` (disjoncteur ouvert 16 fois), avec un p99 encore sous 200 ms et 0,40 % de `not-requested` ; à 800 req/s, 94 à 95 %. La pression CPU de la machine passe de ~30 % (300 req/s) à ~46 % (400), ~63 % (600) et ~70 % (800).

## Limites de la mesure

- Machine : poste de développement à 4 CPU partagés par JMeter, l'instance mesurée (seule limitée), `hospital-registry`, PostgreSQL, Kafka, Keycloak, OSRM, Prometheus et Grafana. La limite « 2 CPU » de l'instance est un plafond, pas une réservation : sous saturation, elle obtient ~1,1 CPU. Le critère R1 suppose 2 CPU réellement disponibles pour l'instance ; cette machine ne les lui donne pas en même temps qu'aux autres services du tir.
- Disque : le SSD SATA de la machine est écarté par les tmpfs (story 11) ; la mesure ne dit rien de PostgreSQL et Kafka sur un disque réel.
- Variabilité : d'un tir par défaut à l'autre sur le même code, le p99 varie de 203 à 457 ms et `not-requested` de 3,25 à 6,18 % (tir d3 et les deux tirs finaux) ; les tirs courts varient plus encore. Les comparaisons de leviers ont été faites sur un tir par défaut chacune : les leviers 3 et 4 ont des gains plus petits que cet écart, ils sont gardés parce que leur effet ciblé est mesuré (mémoire du conteneur ~736 au lieu de ~971 Mio ; pression CPU et échecs de publication en baisse) et plausible, pas sur un gain démontré du p99 ou de `not-requested`.
- Relevé du retard : ~0,2 CPU ajouté pendant les tirs finaux (voir Configuration).
- Fiabilité de la machine : le 2027-01-02, le greffon `docker-buildx` a échoué au lancement sur un bit inversé dans sa copie en cache mémoire (fichier intact sur le disque, `dpkg -V` redevenu propre après éviction du cache) ; incident isolé, sans effet constaté sur les tirs, mais à garder en tête pour une machine de mesure.

## Pistes (décision de l'utilisateur)

- Machine plus puissante, ou JMeter et la supervision sur une autre machine que l'instance et ses dépendances (recours déjà prévu par la décision du 2027-01-01) : c'est la seule piste qui lève le goulot mesuré sans toucher au critère.
- Réserver réellement 2 CPU à l'instance (par exemple `cpuset` dédié ou priorité CPU du conteneur) : hors du périmètre de la story 6 (limites de l'instance inchangées) et au détriment des autres services du tir, dont Kafka et le registre.
- Hors périmètre par décision : cache de distances, moins de candidats, délais allongés.
