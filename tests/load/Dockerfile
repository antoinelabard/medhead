# syntax=docker/dockerfile:1.29.0
# JMeter de la tenue en charge (AD-16) : profil Compose load, réseau backend, jamais en CI.
# Contexte de build : tests/load. Le plan et les fichiers de contrats sont montés par compose.yaml.

FROM eclipse-temurin:21.0.13_9-jre-noble AS download
ARG JMETER_VERSION=5.6.3
# Somme publiée par Apache : https://archive.apache.org/dist/jmeter/binaries/apache-jmeter-5.6.3.tgz.sha512
ARG JMETER_SHA512=5978a1a35edb5a7d428e270564ff49d2b1b257a65e17a759d259a9283fc17093e522fe46f474a043864aea6910683486340706d745fcdf3db1505fd71e689083
ADD https://archive.apache.org/dist/jmeter/binaries/apache-jmeter-${JMETER_VERSION}.tgz /tmp/jmeter.tgz
RUN echo "${JMETER_SHA512}  /tmp/jmeter.tgz" | sha512sum -c - \
    && mkdir /opt/jmeter \
    && tar -xzf /tmp/jmeter.tgz -C /opt/jmeter --strip-components=1 \
    && rm -rf /opt/jmeter/docs /opt/jmeter/printable_docs

FROM eclipse-temurin:21.0.13_9-jre-noble
RUN groupadd --system --gid 10001 medhead \
    && useradd --system --uid 10001 --gid medhead --no-create-home --shell /usr/sbin/nologin medhead \
    && mkdir /results && chown 10001:10001 /results
COPY --from=download /opt/jmeter /opt/jmeter
# Tas de JMeter : 300 fils par défaut, marge pour les résultats et un nombre de fils relevé (--threads de run.sh).
ENV PATH="/opt/jmeter/bin:${PATH}" \
    HEAP="-Xms1g -Xmx2g"
# Résultats écrits dans /results (volume du projet medhead-load), copiés ensuite par tests/load/run.sh.
WORKDIR /results
USER 10001:10001
ENTRYPOINT ["jmeter"]
