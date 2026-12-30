---
id: 6
type: story
title: "L'instance tient 800 requêtes par seconde sous 200 ms"
parent: epic-tenue-en-charge
covers: [R1, R2, R3]
after: [8]
refined: true
hitl: true
risk: high
---

# L'instance tient 800 requêtes par seconde sous 200 ms

## Description

Optimisations de `recommendation-service` sur le chemin que les mesures désignent : l'appel à OSRM. Au tir de référence, OSRM ne répond plus dans les 80 ms bien avant 800 req/s et 98 % des réponses du palier sont `degraded`. La story rend ce chemin observable, l'optimise dans le périmètre fixé ci-dessous, puis versionne le rapport final, que le critère soit tenu ou non. Une personne arrête la pile de démonstration avant les tirs qui comptent, et publie l'image de données OSRM si l'algorithme change (critère 4).

## Requirements

1. **Le chemin OSRM est observable** (R2)
   **Given** un tir lancé par `tests/load/run.sh`
   **When** le palier tourne
   **Then** le tableau de bord Grafana affiche en direct la latence p95 et p99 des appels à OSRM, face au délai de 80 ms, et la part des réponses `degraded`
   **And** les métriques ajoutées sont préfixées `medhead_`, portent l'étiquette `service`, et ne sont servies que sur le port de gestion 8081

2. **Le critère est tenu sur l'instance limitée** (R1)
   **Given** la pile de démonstration arrêtée et l'instance mesurée limitée à 2 CPU et 1 Go, partie chaude
   **When** on lance `tests/load/run.sh` avec ses valeurs par défaut (montée de 120 s, palier de 300 s à 800 req/s)
   **Then** le rapport du palier montre un p99 inférieur à 200 ms et moins de 1 % d'erreurs HTTP, aucune réponse `degraded` et moins de 1 % de `not-requested`
   **And** l'instance mesurée n'est ni tuée faute de mémoire ni redémarrée pendant le tir

3. **Le client de charge réutilise ses connexions** (R1)
   **Given** le plan JMeter versionné
   **When** un tir tourne
   **Then** les requêtes passent par des connexions réutilisées, comme derrière une passerelle, au lieu d'une connexion par requête
   **And** le readme et le rapport versionné le disent

4. **OSRM passe à l'algorithme CH seulement si la mesure le justifie** (R1)
   **Given** le client HTTP vers OSRM corrigé et la latence des appels mesurée (critère 1)
   **When** cette latence reste le goulot au palier
   **Then** les données OSRM sont reconstruites en CH sous une nouvelle étiquette d'image distincte de l'image MLD (convention de nommage d'AD-8 complétée par une note datée), publiée par l'utilisateur ; Compose, Testcontainers et la CI passent à cette étiquette et restent verts, et le tir est rejoué avec elle
   **And** sinon MLD reste, et le rapport versionné dit pourquoi

5. **Le rapport final est versionné** (R1)
   **Given** le dernier tir de la story
   **When** la story se termine, critère tenu ou non
   **Then** `tests/load/` contient le rapport de ce tir (statistiques du palier par libellé), sa configuration (commit, arguments, ressources de l'instance, machine, conteneurs actifs) et une synthèse
   **And** la synthèse donne aussi l'arriéré de l'outbox pendant le tir (R4 à 800 req/s, story 8) ; le readme de l'epic reprend les chiffres et les limites de la mesure

6. **Le début du tir est nominal** (R3)
   **Given** une instance qui vient de se déclarer prête
   **When** on lance `tests/load/run.sh` avec ses valeurs par défaut
   **Then** les 1 000 premières requêtes du tir, montée comprise, ne comptent aucune réponse `degraded` et moins de 1 % de `not-requested`
   **And** le rapport versionné donne ces comptes à part de ceux du palier

7. **Un critère hors d'atteinte est dit, pas masqué** (R1, R3)
   **Given** le périmètre de la story épuisé sans tenir le critère 2 ou le critère 6
   **When** on lit la synthèse versionnée
   **Then** elle donne le débit le plus haut tenu dans le critère, le goulot mesuré et les limites de la machine de mesure
   **And** la story se termine sans déclarer l'epic fini : la suite revient à l'utilisateur

Verify: le rapport versionné d'un tir par défaut sur l'instance 2 CPU / 1 Go, pile de démonstration arrêtée, montre un p99 inférieur à 200 ms, moins de 1 % d'erreurs, aucune réponse `degraded` et moins de 1 % de `not-requested` au palier de 800 req/s, un début de tir sans `degraded`, et Grafana l'affiche pendant le tir ; sinon la synthèse versionnée donne le débit tenu, le goulot et les limites.

## Boundaries

- Must not change: cinq candidats départagés par OSRM, délai OSRM de 80 ms et présence du disjoncteur (AD-8) ; ses réglages (seuil, fenêtre, durée d'ouverture, comptage des dépassements, F13) peuvent changer si la mesure les met en cause, avec une note datée dans AD-8 ; délai d'accusé Kafka de 50 ms et `max.block.ms` aligné (AD-5).
- Must not change: limites de l'instance mesurée (2 CPU, 1 Go) ; préchauffage et readiness de la story 3 ; client `medhead-load-test` réservé au profil `load` (story 5).
- Must not change: le profil `app` seul (aucun port publié en plus, E2E inchangés).
- Touch point: relais et purge de l'outbox de `hospital-registry` — traités par la story 8, pas ici.

## References

- parent — _bmad-output/initiative-medhead-poc/tickets/epic-tenue-en-charge/epic-tenue-en-charge.md, Requirements R1, R2
- architecture — _bmad-output/initiative-medhead-plateforme/architecture-medhead-plateforme/architecture-medhead-plateforme.md, AD-5, AD-8, AD-15, AD-16
- deferred-work — _bmad-output/initiative-medhead-poc/deferred-work.md, entrées ouvertes « démarrage sous rafale », F17 et F13

## Notes

- Decision: 2026-12-30 — tir de référence (`tests/load/results/20261230T212802Z`, code de `develop` après la story 5, pile de démonstration démarrée) : 800 req/s tenus, 0 % d'erreurs HTTP, p99 304 ms ; `degraded` 32 % vers 100 req/s, 82 % à 300 req/s, 98 % au palier ; `not-requested` de 2,4 à 14 % selon la minute ; réponses nominales rares, p99 1,8 s. Goulot : appel à OSRM.
- Decision: 2026-12-30 — périmètre, dans cet ordre : rendre le chemin OSRM observable ; corriger le client HTTP vers OSRM ; régler les fils et les ressources d'OSRM ; CH seulement si la mesure le justifie ; producteur Kafka pour les `not-requested`, dans le délai de 50 ms ; mémoire de la JVM si elle borne le tir. Hors périmètre : cache de distances, moins de candidats.
- Decision: 2026-12-30 — JMeter réutilise ses connexions (choix utilisateur).
- Decision: 2026-12-30 — cinq candidats conservés (choix utilisateur).
- Decision: 2026-12-30 — passage à CH si la mesure le justifie ; l'utilisateur publie l'image de données OSRM ; la story attend cette publication (choix utilisateur).
- Decision: 2026-12-30 — critère hors d'atteinte : rapport honnête et borne, l'utilisateur décide de la suite (choix utilisateur).
- Decision: 2026-12-30 — l'utilisateur arrête lui-même la pile de démonstration avant les tirs qui comptent ; l'agent ne touche jamais au projet `medhead` (choix utilisateur).
- Waits on 8 because: même profil `load`, mêmes tirs sous `tests/load/` et même machine à 4 CPU ; la mesure finale doit tourner avec le relais de la story 8, dont la consommation de CPU fait partie des conditions du tir (la synthèse le dit).
- Decision: 2026-12-29 — démarrage sous forte charge reporté à la story 6 (choix utilisateur, story 3) ; 2026-12-30 — porté par le critère 6 de la story 6, R3 ajouté à ce qu'elle couvre (choix utilisateur).
- High risk, extra check: rejouer le tir final une seconde fois ; les deux rapports doivent tenir le critère, sinon la synthèse le dit.
