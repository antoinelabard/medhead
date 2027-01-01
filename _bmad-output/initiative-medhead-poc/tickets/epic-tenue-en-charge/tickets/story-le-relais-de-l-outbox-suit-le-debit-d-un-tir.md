---
id: 8
type: story
title: "Le relais de l'outbox suit le débit d'un tir"
parent: epic-tenue-en-charge
covers: [R4]
after: [5]
refined: true
hitl: false
risk: medium
---

# Le relais de l'outbox suit le débit d'un tir

## Description

Au tir de la story 4, le relais de l'outbox de `hospital-registry` plafonne à environ 120 lignes/s alors qu'un tir à 200 req/s en produit environ 600/s : les lignes non relayées s'accumulent pendant le tir (64 654 au pic) et mettent environ 9 minutes à se résorber. À 800 req/s, l'outbox grossirait d'environ 2 300 lignes/s, et la purge de la story 4 parcourt alors toute la table à chaque lot. La story fait suivre le débit au relais, sans changer ses garanties, et donne un index à la purge. La mesure finale de la story 6 tourne avec ce relais. Une personne arrête la pile de démonstration avant les tirs qui comptent.

## Requirements

1. **Le relais suit le débit du tir** (R4)
   **Given** un tir par défaut (`tests/load/run.sh`, palier de 800 req/s)
   **When** le palier tourne
   **Then** le nombre de lignes d'outbox non relayées reste borné, sans croissance continue sur le palier
   **And** il revient à zéro dans la minute qui suit la dernière écriture dans l'outbox

2. **Les garanties du relais ne changent pas** (R4)
   **Given** des lignes d'outbox de plusieurs hôpitaux en attente
   **When** le relais les publie, y compris par lots
   **Then** les événements d'un même hôpital arrivent sur Kafka dans l'ordre de séquence, et une ligne n'est marquée relayée qu'après l'accusé de Kafka
   **And** un échec d'envoi laisse la ligne non relayée, réessayée au cycle suivant, sans saut d'ordre ; prouvé en test d'intégration

3. **La purge s'appuie sur un index** (R4)
   **Given** une outbox de plusieurs centaines de milliers de lignes
   **When** la purge de la story 4 sélectionne un lot
   **Then** le plan d'exécution passe par un index partiel limité aux lignes relayées, sans parcourir toute la table ; la forme de l'index et la requête peuvent changer, une ligne non relayée n'étant jamais purgée
   **And** l'index arrive par une nouvelle migration `V3` ; `V1` et `V2` ne changent pas

Verify: pendant un tir par défaut, les lignes non relayées restent bornées au palier et retombent à zéro dans la minute qui suit la dernière écriture ; la requête de purge passe par l'index ; l'ordre et l'accusé avant marquage sont prouvés en test d'intégration.

## Boundaries

- Must not change: le relais reste seul à publier l'outbox (AD-6) ; la purge ne touche jamais une ligne non relayée (story 4) ; rétention et intervalle de purge par défaut.
- Must not change: les sujets, clés et contenus des événements publiés (contrats de `contracts/events/`).
- Touch point: `recommendation-service` — inchangé ici ; ses optimisations sont la story 6.

## References

- parent — _bmad-output/initiative-medhead-poc/tickets/epic-tenue-en-charge/epic-tenue-en-charge.md, Requirements R4
- architecture — _bmad-output/initiative-medhead-plateforme/architecture-medhead-plateforme/architecture-medhead-plateforme.md, AD-6, AD-13
- deferred-work — _bmad-output/initiative-medhead-poc/deferred-work.md, entrées ouvertes de la story 4 (débit du relais, coût de la requête de purge)

## Notes

- Decision: 2026-12-30 — story ajoutée avant la story 6 pour le relais et l'index de purge (choix utilisateur, raffinement de la story 6).
- Decision: 2027-01-01 — remplace la décision du 2026-12-30 : l'agent arrête et relance lui-même la pile de démonstration (projet `medhead`) autour des tirs, sans consulter l'utilisateur ; elle ne porte aucune donnée importante (choix utilisateur).
- Decision: 2027-01-01 — critère 1 reformulé après le tir de la story : « revient à zéro dans la minute qui suit la dernière écriture » au lieu de « la fin du tir ». Le relais suit (au plus 285 lignes en attente), mais le consommateur des demandes de réservation du registre (~400/s) prend ~150 000 demandes de retard à 800 req/s et écrit encore 12 min 30 s après le tir ; son débit devient une nouvelle story (choix utilisateur).
- Waits on 5 because: le tir passe par `tests/load/run.sh` avec le client du profil `load` (story 5) et la purge de la story 4.
- Decision: 2026-12-30 — index partiel par migration `V3` accepté (choix utilisateur, même raffinement) ; la décision « aucune migration V3 » de la story 4 ne valait que pour elle.
