---
id: 11
type: story
title: "Les tirs de charge ne dépendent pas du disque de la machine"
parent: epic-tenue-en-charge
covers: [R1, R4]
after: [10]
refined: true
hitl: false
risk: low
---

# Les tirs de charge ne dépendent pas du disque de la machine

## Description

Sur la machine des mesures (SSD SATA de 120 Go d'entrée de gamme, 4 CPU partagés), les tirs de la story 10 ont buté sur les synchronisations disque du WAL de PostgreSQL : plus de 20 s par `fsync`, transactions du registre en attente, Kafka et l'instance mesurée ralentis, 39 à 66 % d'erreurs. Avec PostgreSQL et Kafka en mémoire (tmpfs) pour le seul projet `medhead-load`, le même code donne 0,04 % d'erreurs, et le retard du consommateur des demandes revient à zéro en moins de 30 s (`tests/load/results/20270101T185124Z`). La story fait de cette condition le mode par défaut des tirs, dit clairement dans chaque résultat dans quelle condition le tir a tourné, et garde le tir sur disque en option.

## Requirements

1. **Un tir par défaut ne touche pas au disque pour PostgreSQL et Kafka** (R1, R4)
   **Given** `tests/load/run.sh` lancé sans option de stockage
   **When** le projet `medhead-load` démarre
   **Then** les données de PostgreSQL et de Kafka de ce projet sont en tmpfs, de taille bornée
   **And** la pile de démonstration (projet `medhead`) et ses volumes sont inchangés

2. **La condition du tir est consignée** (R1)
   **Given** un tir terminé, réussi ou non
   **When** on lit `run.txt`
   **Then** il indique le stockage de PostgreSQL et de Kafka (tmpfs ou disque), la mémoire disponible au départ et l'occupation des tmpfs en fin de tir
   **And** le readme dit que la mesure par défaut écarte le disque de la machine, et ce que cela ne mesure pas

3. **Le tir sur disque reste possible et le tir ne se lance pas sans la mémoire nécessaire** (R1)
   **Given** `run.sh --disk`, ou une machine dont la mémoire disponible ne couvre pas les tmpfs
   **When** le tir est demandé
   **Then** `--disk` tourne sur les volumes comme avant
   **And** sans mémoire suffisante en mode tmpfs, `run.sh` s'arrête sans rien démarrer, en donnant la mémoire requise et disponible

Verify: un tir par défaut tourne avec PostgreSQL et Kafka en tmpfs et `run.txt` le dit avec l'occupation en fin de tir ; un tir court `--disk` tourne sur volumes ; la démo est intacte.

## Boundaries

- Must not change: `compose.yaml` pour le profil `app` (la démo garde ses volumes), le code des services, le plan JMeter (story 9), les seuils du critère.
- Must not change: l'instance mesurée (2 CPU, 1 Go, Decision 2026-12-21).
- Out of scope: le CPU partagé de la machine (instance mesurée en `degraded` au tir tmpfs), laissé aux stories 9 et 6 ; une machine de mesure plus puissante.

## References

- parent — _bmad-output/initiative-medhead-poc/tickets/epic-tenue-en-charge/epic-tenue-en-charge.md, Requirements R1, R4
- sister — _bmad-output/initiative-medhead-poc/tickets/epic-tenue-en-charge/tickets/story-le-registre-traite-les-demandes-de-reservation-au-debit-d-un-tir-plan.md, Implementation Notes (tirs sur disque et tir tmpfs)
- deferred-work — _bmad-output/initiative-medhead-poc/deferred-work.md, entrée de la story 10 (goulot du disque)

## Notes

- Decision: 2027-01-01 — critère 1 de la story 10 non tenu sur disque ; l'utilisateur choisit d'écarter le disque des tirs (tmpfs, piste A) plutôt que de changer de machine (piste B, gardée si le CPU bloque encore) ou de renégocier l'instance mesurée.
- Decision: 2027-01-01 — tmpfs par défaut, `--disk` en option (choix de l'agent, la mesure par défaut devant être reproductible sur cette machine).
- Waits on 10 because: ordre de la chaîne ; le tir de vérification tourne avec le registre définitif.
