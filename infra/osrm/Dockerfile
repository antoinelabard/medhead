# syntax=docker/dockerfile:1.29.0
# Image de données de routing-service (AD-8) : OSRM et l'extrait OpenStreetMap du Grand Londres, prétraité (profil
# voiture, algorithme MLD). Construite et publiée par .github/workflows/osrm-data.yml ; utilisée telle quelle par
# Compose et Testcontainers. L'étiquette publiée est OSRM_DATA_TAG, révisée à chaque changement de l'image (une
# étiquette publiée n'est jamais réécrite). Changer d'extrait : OSRM_EXTRACT_URL, la somme sha256 de ADD --checksum,
# OSRM_EXTRACT_DATE et OSRM_DATA_TAG.

ARG OSRM_IMAGE=ghcr.io/project-osrm/osrm-backend:v26.11.0-debian

FROM ${OSRM_IMAGE} AS prepare
# Instantané annuel conservé par Geofabrik : construction reproductible, contenu vérifié par sa somme.
ARG OSRM_EXTRACT_URL=https://download.geofabrik.de/europe/united-kingdom/england/greater-london/greater-london-260101.osm.pbf
ADD --checksum=sha256:c5b032b45475ca68a0b993c3927c688142c671f3f271d074b233eafeac2e20fe \
    ${OSRM_EXTRACT_URL} /data/greater-london.osm.pbf
RUN osrm-extract -p /opt/car.lua /data/greater-london.osm.pbf \
    && osrm-partition /data/greater-london.osrm \
    && osrm-customize /data/greater-london.osrm \
    && rm /data/greater-london.osm.pbf

FROM ${OSRM_IMAGE}
ARG OSRM_DATA_TAG=2026-12-14.1
ARG OSRM_EXTRACT_DATE=2026-01-01
LABEL org.opencontainers.image.title="medhead-osrm-data" \
      org.opencontainers.image.description="OSRM 26.11.0 et l'extrait OpenStreetMap du Grand Londres du ${OSRM_EXTRACT_DATE} (Geofabrik, © contributeurs OpenStreetMap, ODbL)" \
      org.opencontainers.image.version="${OSRM_DATA_TAG}" \
      org.opencontainers.image.licenses="ODbL-1.0"
# curl sert uniquement à la sonde de santé (l'image OSRM n'a ni curl, ni wget, ni bash).
# apt-get update réessayé : un miroir Ubuntu en cours de synchronisation renvoie un index de taille inattendue
# (« Mirror sync in progress? »), passager.
RUN for attempt in 1 2 3; do apt-get update && break; [ "$attempt" = 3 ] && exit 1; sleep 20; done \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system --gid 10001 osrm \
    && useradd --system --uid 10001 --gid osrm --no-create-home --shell /usr/sbin/nologin osrm
COPY --from=prepare --chown=10001:10001 /data/ /data/
USER 10001:10001
EXPOSE 5000
# Sonde : une requête de plus proche voisin au centre de Londres doit répondre « Ok ».
HEALTHCHECK --interval=10s --timeout=3s --start-period=20s --retries=6 \
    CMD ["curl", "-fsS", "-o", "/dev/null", "http://127.0.0.1:5000/nearest/v1/driving/-0.1276,51.5072"]
# Niveau WARNING : au niveau INFO, osrm-routed journalise chaque requête avec son chemin, donc les coordonnées des
# urgences (R7, AD-15) ; les avertissements et erreurs restent visibles.
ENTRYPOINT ["osrm-routed", "--verbosity", "WARNING", "--algorithm", "mld", "--max-table-size", "100", \
    "/data/greater-london.osrm"]
