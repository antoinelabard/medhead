# syntax=docker/dockerfile:1.29.0
# Contexte de build : racine du dépôt (contrat OpenAPI, référentiel et POM parent).

# Extrait les seuls pom.xml de tous les modules : la couche des dépendances reste en cache
# tant qu'aucun POM ne change, sans lister les modules ici.
FROM eclipse-temurin:25.0.5.1_2-jdk-noble AS poms
COPY services/ /src/services/
RUN mkdir /poms && cd /src && find services -name pom.xml -exec cp --parents {} /poms/ \;

FROM eclipse-temurin:25.0.5.1_2-jdk-noble AS build
# unzip : sans lui, le wrapper Maven télécharge le .tar.gz, dont la somme ne correspond pas au .zip épinglé.
RUN apt-get update \
    && apt-get install -y --no-install-recommends unzip \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /workspace
# Distribution Maven du wrapper dans sa propre couche, hors du cache de montage /root/.m2 (non conservé entre
# exécutions de CI) : une modification de POM ne la retélécharge pas. Réessais espacés contre les refus 429 de
# Maven Central.
ENV MAVEN_USER_HOME=/opt/maven-user-home
COPY .mvn/wrapper/ .mvn/wrapper/
COPY mvnw ./
RUN for attempt in 1 2 3 4 5; do ./mvnw -q -v > /dev/null && exit 0; [ "$attempt" -lt 5 ] && sleep $((attempt * 15)); done; exit 1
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
ENV MEDHEAD_RECOMMENDATION_SERVICE_SPECIALTIES_FILE=file:/app/reference/specialties.json \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
USER 10001:10001
EXPOSE 8080 8081
HEALTHCHECK --interval=10s --timeout=3s --start-period=30s --retries=6 \
    CMD ["bash", "-c", "exec 3<>/dev/tcp/127.0.0.1/8081 && printf 'GET /actuator/health/readiness HTTP/1.0\\r\\nHost: localhost\\r\\n\\r\\n' >&3 && grep -q '\"status\":\"UP\"' <&3"]
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
