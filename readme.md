# MedHead

Plateforme MedHead : PoC d'intervention d'urgence.

## Démarrer la PoC

Prérequis : Docker avec Compose. Rien d'autre n'est nécessaire pour lancer la PoC.

```bash
docker compose --profile app up -d --build --wait
```

Ouvrir <https://localhost> et accepter le certificat auto-signé : la liste des spécialités NHS s'affiche.

- Le certificat TLS de développement est généré au premier démarrage par le service `edge-cert`, dans le volume `edge-certs` (jamais versionné). Pour le régénérer : `docker compose --profile app down -v`.
- Seul `edge` publie un port, 443 par défaut. Si ce port est pris ou interdit (Docker rootless), copier `.env.example` en `.env` et définir `MEDHEAD_EDGE_PORT=8443`, puis ouvrir <https://localhost:8443>.
- L'API est servie sous `/api/v1/…` ; Actuator n'est pas exposé ; les services n'ont aucune sortie hors de Docker.
- `hospital-registry` démarre avec les autres services (squelette sans API pour l'instant, non routé par `edge`).
- Kafka (KRaft, un nœud) n'est joignable que sur le réseau interne `backend`. Les topics sont déclarés une seule fois dans `infra/kafka/topics.yaml` ; le service ponctuel `kafka-init` les crée ou aligne leur configuration (sans reconstruire d'image : le fichier est monté) avant le démarrage des services, et échoue si le nombre de partitions d'un topic existant a changé (créer alors un topic `.v<n+1>`).

Builder et tester hors conteneur (JDK 25, Node ≥ 22.22.3, `.nvmrc` : 24) :

```bash
./mvnw -B verify
cd frontend && npm ci && npm run test:ci && npm run build
```

Le code serveur et le client Angular sont générés depuis `contracts/openapi/medhead-api.yaml` à chaque build (`./mvnw`, `npm test`, `npm run build`, `npm start`) ; ils ne sont pas versionnés.

## Intégration continue

Chaque push et chaque pull request, sur toute branche, lancent le workflow `CI` (`.github/workflows/ci.yml`) : jobs **Tests Java** (`./mvnw -B verify`), **Tests Angular** (`npm ci`, `npm run test:ci`, `npm run build`) puis **Image** de chaque service (`frontend`, `recommendation-service`, `hospital-registry`, `kafka-init`), construites seulement si les tests passent. Sur un push vers `develop` ou `main` (merge d'une PR), chaque image est publiée dans GHCR sous `ghcr.io/<owner>/medhead-<service>`, étiquetée `sha-<court>` et avec la version du POM racine (jamais `latest`) : une version `-SNAPSHOT` n'est posée que depuis `develop`, une version finale que depuis `main` ; ailleurs, les images sont seulement construites. Les rapports JUnit sont résumés sur la page de l'exécution (onglet Actions) et téléchargeables en artefacts `java-test-reports` et `frontend-test-reports`.

`main` et `develop` sont protégées par le ruleset versionné `.github/rulesets/gitflow.json` : PR obligatoire, checks `Tests Java`, `Tests Angular`, `Image frontend`, `Image recommendation-service`, `Image hospital-registry` et `Image kafka-init` requis, ni push forcé ni suppression, aucun contournement (administrateurs compris). Un administrateur l'applique ou le met à jour avec `.github/rulesets/apply.sh`.
