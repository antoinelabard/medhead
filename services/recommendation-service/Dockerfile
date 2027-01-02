# syntax=docker/dockerfile:1.29.0
# Contexte de build : racine du dépôt (contrat OpenAPI, référentiel et POM parent).

# Extrait les seuls pom.xml de tous les modules : la couche des dépendances reste en cache
# tant qu'aucun POM ne change, sans lister les modules ici.
FROM eclipse-temurin:25.0.5.1_2-jdk-noble AS poms
COPY services/ /src/services/
RUN mkdir /poms && cd /src && find services -name pom.xml -exec cp --parents {} /poms/ \;

FROM eclipse-temurin:25.0.5.1_2-jdk-noble AS build
# unzip : sans lui, le wrapper Maven télécharge le .tar.gz, dont la somme ne correspond pas au .zip épinglé.
# apt-get update réessayé : un miroir Ubuntu en cours de synchronisation renvoie un index de taille inattendue
# (« Mirror sync in progress? »), passager.
RUN for attempt in 1 2 3; do apt-get update && break; [ "$attempt" = 3 ] && exit 1; sleep 20; done \
    && apt-get install -y --no-install-recommends unzip \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /workspace
# Distribution Maven du wrapper dans sa propre couche, hors du cache de montage /root/.m2 (non conservé entre
# exécutions de CI) : une modification de POM ne la retélécharge pas. Repli sur le miroir Google quand Maven
# Central la refuse (429) : voir .mvn/wrapper/download-maven.sh.
ENV MAVEN_USER_HOME=/opt/maven-user-home
COPY .mvn/wrapper/ .mvn/wrapper/
COPY mvnw ./
RUN .mvn/wrapper/download-maven.sh
# Paramètres Maven (repli sur le miroir Google) après la couche du wrapper : les retoucher ne la rebâtit pas.
COPY .mvn/ .mvn/
COPY pom.xml ./
COPY contracts/ contracts/
COPY --from=poms /poms/services/ services/
RUN --mount=type=cache,target=/root/.m2 \
    for attempt in 1 2 3; do \
        ./mvnw -B -q -pl services/recommendation-service -am dependency:go-offline && exit 0; [ "$attempt" -lt 3 ] && sleep $((attempt * 20)); \
    done; exit 1
# Tous les modules : le POM parent les déclare tous.
COPY services/ services/
RUN --mount=type=cache,target=/root/.m2 \
    ./mvnw -B -q -pl services/recommendation-service -am package -DskipTests \
    && cp services/recommendation-service/target/recommendation-service-*.jar /workspace/app.jar

FROM eclipse-temurin:25.0.5.1_2-jre-noble
RUN groupadd --system --gid 10001 medhead \
    && useradd --system --uid 10001 --gid medhead --no-create-home --shell /usr/sbin/nologin medhead
WORKDIR /app
COPY --from=build /workspace/app.jar app.jar
# Le référentiel est aussi embarqué dans le jar ; ce fichier sert de valeur par défaut surchargeable.
COPY contracts/reference/specialties.json /app/reference/specialties.json
# Tas à 50 % de la mémoire du conteneur : sous la limite de 1 Go de l'instance mesurée, la moitié restante couvre
# métaspace, code compilé, piles et tampons (à 75 %, le conteneur montait à ~970 Mio sur 1 024 en tir de charge).
# Vaut aussi pour l'instance de démonstration, sans limite mémoire : son tas peut alors prendre la moitié de la machine.
ENV MEDHEAD_RECOMMENDATION_SERVICE_SPECIALTIES_FILE=file:/app/reference/specialties.json \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=50"
USER 10001:10001
EXPOSE 8080 8081
HEALTHCHECK --interval=10s --timeout=3s --start-period=30s --retries=6 \
    CMD ["bash", "-c", "exec 3<>/dev/tcp/127.0.0.1/8081 && printf 'GET /actuator/health/readiness HTTP/1.0\\r\\nHost: localhost\\r\\n\\r\\n' >&3 && grep -q '\"status\":\"UP\"' <&3"]
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
