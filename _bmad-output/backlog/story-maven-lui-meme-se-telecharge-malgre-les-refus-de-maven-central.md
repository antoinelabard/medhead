---
id: 2
type: story
title: "Maven lui-même se télécharge malgré les refus de Maven Central"
parent: none
covers: []
after: []
refined: true
hitl: false
risk: low
---

# Maven lui-même se télécharge malgré les refus de Maven Central

## Description

Quand Maven Central refuse la distribution Maven au wrapper (429), elle est prise sur le miroir officiel de Google, dans les builds Docker des services Java comme dans le job Tests Java, par un seul script partagé.

## Requirements

1. **Repli de la distribution Maven**
   **Given** Maven Central refuse la distribution Maven épinglée dans `.mvn/wrapper/maven-wrapper.properties`
   **When** un build Docker Java ou le job Tests Java prépare Maven
   **Then** la distribution est prise sur `https://maven-central.storage-download.googleapis.com/maven2`, sa somme sha256 épinglée vérifiée par le wrapper
   **And** elle est rangée là où `./mvnw` l'attend pour Maven Central : les commandes suivantes ne la retéléchargent pas ; si les deux sources échouent, l'étape échoue

2. **Un seul script**
   **Given** les deux Dockerfiles Java et le job Tests Java
   **When** ils préparent Maven
   **Then** ils appellent le même script versionné, au lieu de trois boucles de réessai

## Boundaries

- Must not change: la version et la somme épinglées de Maven, le repli des dépendances (`.mvn/settings.xml`), le cache du wrapper du job Tests Java, l'ordre des couches Docker (le wrapper avant les POM).

## References

- deferred-work — _bmad-output/initiative-medhead-poc/deferred-work.md, entrée « Dans les builds Docker des services Java, la distribution Maven reste téléchargée depuis Maven Central seul »
- story — _bmad-output/backlog/story-les-builds-maven-resistent-aux-refus-de-maven-central.md

## Notes

- Decision: 2026-12-14 — story demandée par l'utilisateur après l'échec de l'image hospital-registry sur la PR #28 (4 refus 429 sur `apache-maven-3.9.16-bin.zip`).
