#!/bin/sh
# Prépare la distribution Maven épinglée du wrapper, avec repli quand Maven Central la refuse (429 constatés sur
# les PR #23 et #28). Appelé par le job Tests Java (ci.yml) et par la couche wrapper des Dockerfiles Java ;
# à lancer depuis la racine du dépôt.
#
# Essais sur Maven Central, puis sur le miroir officiel de Google ; le wrapper vérifie la somme sha256 épinglée
# dans .mvn/wrapper/maven-wrapper.properties quelle que soit la source. Le wrapper range Maven dans un dossier
# nommé d'après un hachage de l'URL (fonction hash_string de mvnw) : une copie prise sur le miroir est renommée
# sous le nom attendu pour Maven Central, pour que les ./mvnw suivants la retrouvent sans téléchargement.
set -u

mirror=https://maven-central.storage-download.googleapis.com/maven2
for repository in "" "${mirror}"; do
  attempt=1
  while [ "${attempt}" -le 3 ]; do
    if MVNW_REPOURL="${repository}" ./mvnw -q -v > /dev/null; then
      if [ -n "${repository}" ]; then
        eval "$(sed -n '/^hash_string()/,/^}/p' mvnw)"
        url="$(sed -n 's/^distributionUrl=//p' .mvn/wrapper/maven-wrapper.properties | tr -d '\r')"
        name="${url##*/}"; name="${name%.*}"; name="${name%-bin}"
        dists="${MAVEN_USER_HOME:-${HOME}/.m2}/wrapper/dists/${name}"
        central_hash="$(hash_string "${url}")"
        mirror_hash="$(hash_string "${mirror}/org/apache/maven/${url#*/org/apache/maven/}")"
        if [ -z "${central_hash}" ] || [ -z "${mirror_hash}" ]; then
          echo "hash_string introuvable dans mvnw : renommage impossible" >&2
          exit 1
        fi
        mv "${dists}/${mirror_hash}" "${dists}/${central_hash}" || exit 1
        ./mvnw -q -v > /dev/null || exit 1
      fi
      exit 0
    fi
    [ "${attempt}" -lt 3 ] && sleep 10
    attempt=$((attempt + 1))
  done
done
echo "Distribution Maven introuvable sur Maven Central comme sur le miroir ${mirror}" >&2
exit 1
