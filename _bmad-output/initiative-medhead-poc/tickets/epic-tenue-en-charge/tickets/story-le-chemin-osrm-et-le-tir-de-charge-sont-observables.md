---
id: 9
type: story
title: "Le chemin OSRM et le tir de charge sont observables"
parent: epic-tenue-en-charge
covers: [R1, R2, R3]
after: [11]
refined: true
hitl: false
risk: medium
---

# Le chemin OSRM et le tir de charge sont observables

## Description

Avant d'optimiser (story 6), rendre mesurable ce que le tir de référence n'a pas pu montrer : la latence des appels à OSRM et la part des réponses `degraded` côté serveur, un client de charge qui réutilise ses connexions, et le début du tir compté à part. La story se termine par un nouveau tir de référence avec ce dispositif ; ses chiffres servent au plan de la story 6. Aucune optimisation ici.

## Requirements

1. **Le chemin OSRM est observable** (R2)
   **Given** un tir lancé par `tests/load/run.sh`
   **When** le palier tourne
   **Then** le tableau de bord Grafana affiche en direct la latence p95 et p99 des appels à OSRM, face au délai de 80 ms, et la part des réponses `degraded`
   **And** les métriques ajoutées sont préfixées `medhead_`, portent l'étiquette `service`, ne portent aucune coordonnée (AD-15), et ne sont servies que sur le port de gestion 8081

2. **Le client de charge réutilise ses connexions** (R1)
   **Given** le plan JMeter versionné
   **When** un tir tourne
   **Then** les requêtes passent par des connexions réutilisées, comme derrière une passerelle, au lieu d'une connexion par requête, à une cadence imposée qui ne dépend pas des temps de réponse
   **And** le readme dit ce modèle de charge et sa différence avec le modèle ouvert précédent

3. **Le début du tir est compté à part** (R3)
   **Given** un tir lancé par `tests/load/run.sh`
   **When** il se termine
   **Then** la synthèse donne, à part de celles du palier, les réponses `degraded` et `not-requested` des 1 000 premières requêtes, montée comprise
   **And** `run.txt` consigne aussi les limites de l'instance mesurée (CPU, mémoire)

4. **Un nouveau tir de référence est consigné** (R1)
   **Given** la pile de démonstration arrêtée et le dispositif des critères 1 à 3
   **When** on lance `tests/load/run.sh` avec ses valeurs par défaut
   **Then** le plan de la story porte ses chiffres (palier par libellé, début du tir, latence OSRM, part `degraded`, CPU de `routing-service` et de l'instance) et le goulot qu'ils désignent
   **And** rien n'est optimisé : le critère de R1 n'est pas attendu ici

Verify: pendant un tir par défaut, Grafana affiche la latence des appels à OSRM et la part `degraded` ; JMeter réutilise ses connexions ; la synthèse compte les 1 000 premières requêtes à part ; le plan porte les chiffres du nouveau tir de référence.

## Boundaries

- Must not change: comportement de `recommendation-service` (cinq candidats, 80 ms, disjoncteur et ses réglages, 50 ms) ; client HTTP vers OSRM, OSRM, producteur Kafka, JVM : optimisations de la story 6.
- Must not change: profil `app` seul (aucun port publié en plus, E2E inchangés) ; préchauffage de la story 3 ; client `medhead-load-test` réservé au profil `load`.
- Touch point: `tests/load/` et le tableau de bord, repris par la story 6 pour ses tirs et son rapport final.

## References

- parent — _bmad-output/initiative-medhead-poc/tickets/epic-tenue-en-charge/epic-tenue-en-charge.md, Requirements R1, R2, R3
- architecture — _bmad-output/initiative-medhead-plateforme/architecture-medhead-plateforme/architecture-medhead-plateforme.md, AD-8, AD-15, AD-16
- sister — _bmad-output/initiative-medhead-poc/tickets/epic-tenue-en-charge/tickets/story-l-instance-tient-800-requetes-par-seconde-sous-200-ms.md

## Notes

- Decision: 2027-01-01 — story détachée de la story 6 (critères 1 et 3, comptage du critère 6) pour que le plan des optimisations parte d'un tir mesuré avec ce dispositif (choix utilisateur).
- Decision: 2026-12-30 — JMeter réutilise ses connexions (choix utilisateur, raffinement de la story 6). Le modèle ouvert actuel crée un fil par arrivée et ne peut donc réutiliser aucune connexion.
- Decision: 2027-01-01 — remplace la décision du 2026-12-30 : l'agent arrête et relance lui-même la pile de démonstration (projet `medhead`) autour des tirs, sans consulter l'utilisateur ; elle ne porte aucune donnée importante (choix utilisateur).
- Waits on 11 because: le tir de référence doit tourner avec le registre définitif (relais de la story 8, consommateur des demandes de la story 10), dont la consommation de CPU fait partie des conditions du tir, et dans la condition de stockage de la story 11 (tmpfs par défaut) ; `run.sh` est modifié par les deux stories.
