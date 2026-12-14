---
id: 1
type: story
title: "Les builds Maven résistent aux refus de Maven Central"
parent: none
covers: []
after: []
refined: true
hitl: false
risk: low
---

# Les builds Maven résistent aux refus de Maven Central

## Description

Quand Maven Central refuse une dépendance (429), Maven la prend sur le miroir officiel de Google, dans le job Tests Java comme dans les builds Docker des services Java ; les relances manuelles deviennent inutiles.

## Requirements

1. **Repli des dépendances sur le miroir**
   **Given** Maven Central refuse une dépendance ou un plugin (429 ou autre erreur de transfert)
   **When** `./mvnw` résout les dépendances, en CI, dans un build Docker ou sur un poste
   **Then** la dépendance est prise sur `https://maven-central.storage-download.googleapis.com/maven2`
   **And** sa somme de contrôle est vérifiée comme pour Maven Central ; si les deux sources échouent, le build échoue en nommant la dépendance

2. **Une seule configuration**
   **Given** un développeur, la CI ou un `Dockerfile` Java
   **When** il lance `./mvnw` depuis la racine du dépôt
   **Then** le repli s'applique sans option à passer, par un fichier versionné sous `.mvn/`

3. **Sans changement de résultat**
   **Given** Maven Central disponible
   **When** on lance `./mvnw -B verify`
   **Then** le build et ses 171 tests passent comme avant, et les images se construisent

## Boundaries

- Must not change: les versions des dépendances, le téléchargement de Maven par le wrapper (déjà traité dans le job Tests Java), le cache des couches Docker.

## References

- deferred-work — _bmad-output/initiative-medhead-poc/deferred-work.md, entrée « Les builds Docker des services Java échouent encore quand Maven Central refuse une dépendance »
- retrospective — _bmad-output/initiative-medhead-poc/tickets/epic-recommandation-hopital/epic-recommandation-hopital-retrospective.md, leçon L1

## Notes

- Decision: 2026-12-14 — story demandée par l'utilisateur après des refus sur les PR #23, #24, #25 et #27 (spring-boot-starter-parent, tests Java et images).
- Decision: 2026-12-14 — confirmé par l'utilisateur : le miroir est déclaré comme dépôt supplémentaire dans des paramètres Maven versionnés (`.mvn/settings.xml`, chargé par `.mvn/maven.config`), pas comme `mirrorOf central` : Maven essaie alors chaque dépôt et ne tombe sur le miroir que si Maven Central échoue.
