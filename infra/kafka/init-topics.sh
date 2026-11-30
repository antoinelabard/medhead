#!/usr/bin/env bash
# Crée ou aligne les topics déclarés dans topics.yaml, puis vérifie le résultat.
# Idempotent : crée les topics absents ; pour un topic existant, n'écrit que l'écart entre sa
# configuration dynamique et la déclaration (clés ajoutées, modifiées ou supprimées) ; échoue si le
# nombre de partitions ou le facteur de réplication diffère (ils ne changent jamais, AD-3).
# Limite : les valeurs de configuration ne contiennent pas de virgule.
set -euo pipefail

topics_file="${MEDHEAD_KAFKA_TOPICS_FILE:-/etc/medhead/topics.yaml}"
bootstrap="${MEDHEAD_KAFKA_BOOTSTRAP_SERVERS:-kafka:9092}"
bin=/opt/kafka/bin

log() { echo "[kafka-init] $*"; }

# Attend que le broker réponde (le healthcheck Compose couvre le cas nominal).
for attempt in $(seq 1 30); do
  "${bin}/kafka-broker-api-versions.sh" --bootstrap-server "${bootstrap}" >/dev/null 2>&1 && break
  [[ ${attempt} -eq 30 ]] && { log "broker ${bootstrap} injoignable"; exit 1; }
  sleep 2
done

# Ligne « Topic: <nom> ... PartitionCount: n ReplicationFactor: r ... » du topic exact (--topic est une regex).
describe_line() {
  "${bin}/kafka-topics.sh" --bootstrap-server "${bootstrap}" --describe --topic "$1" \
    | awk -v t="$1" -F'\t' '$1 == "Topic: " t { print; exit }'
}
field() { sed -n "s/.*$1: *\([0-9]*\).*/\1/p" <<<"$2"; }

# Surcharges dynamiques du topic, triées, au format clé=valeur.
dynamic_configs() {
  "${bin}/kafka-configs.sh" --bootstrap-server "${bootstrap}" --describe --entity-type topics --entity-name "$1" \
    | sed -n 's/^ *\([a-z][a-z0-9.]*=[^ ]*\) sensitive=.*/\1/p' | sort
}

existing="$("${bin}/kafka-topics.sh" --bootstrap-server "${bootstrap}" --list)"
count="$(yq '.topics | length' "${topics_file}")"
failed=0

for i in $(seq 0 $((count - 1))); do
  name="$(yq ".topics[${i}].name" "${topics_file}")"
  partitions="$(yq ".topics[${i}].partitions" "${topics_file}")"
  replication="$(yq ".topics[${i}].replicationFactor" "${topics_file}")"
  declared="$(yq ".topics[${i}].config // {} | to_entries | .[] | .key + \"=\" + (.value | tostring)" "${topics_file}" | sort)"

  if ! grep -qxF "${name}" <<<"${existing}"; then
    create_args=()
    while IFS= read -r c; do [[ -n "${c}" ]] && create_args+=(--config "${c}"); done <<<"${declared}"
    "${bin}/kafka-topics.sh" --bootstrap-server "${bootstrap}" --create --topic "${name}" \
      --partitions "${partitions}" --replication-factor "${replication}" "${create_args[@]}" >/dev/null
    log "créé     ${name} (${partitions} partitions, réplication ${replication}, ${declared//$'\n'/ })"
  else
    line="$(describe_line "${name}")"
    if [[ "$(field PartitionCount "${line}")" != "${partitions}" || "$(field ReplicationFactor "${line}")" != "${replication}" ]]; then
      log "ERREUR ${name} : $(field PartitionCount "${line}") partitions / réplication $(field ReplicationFactor "${line}") existantes, ${partitions} / ${replication} déclarées (interdit, créer un topic .v<n+1>)"
      failed=1
      continue
    fi
    current="$(dynamic_configs "${name}")"
    to_set="$(comm -13 <(echo "${current}") <(echo "${declared}") | grep -v '^$' || true)"
    to_delete="$(comm -23 <(cut -d= -f1 <<<"${current}" | sort -u) <(cut -d= -f1 <<<"${declared}" | sort -u) | grep -v '^$' || true)"
    if [[ -z "${to_set}" && -z "${to_delete}" ]]; then
      log "conforme ${name}"
    else
      alter_args=()
      [[ -n "${to_set}" ]] && alter_args+=(--add-config "$(paste -sd, <<<"${to_set}")")
      [[ -n "${to_delete}" ]] && alter_args+=(--delete-config "$(paste -sd, <<<"${to_delete}")")
      "${bin}/kafka-configs.sh" --bootstrap-server "${bootstrap}" --alter --entity-type topics --entity-name "${name}" \
        "${alter_args[@]}" >/dev/null
      log "aligné   ${name} (écrit : ${to_set//$'\n'/ } ; supprimé : ${to_delete//$'\n'/ })"
    fi
  fi

  # Vérification complète contre la déclaration.
  line="$(describe_line "${name}")"
  actual="$(dynamic_configs "${name}")"
  if [[ "$(field PartitionCount "${line}")" != "${partitions}" || "$(field ReplicationFactor "${line}")" != "${replication}" || "${actual}" != "${declared}" ]]; then
    log "ERREUR ${name} : état après alignement non conforme (${line//$'\t'/ } ; configuration : ${actual//$'\n'/ })"
    failed=1
  fi
done

if [[ ${failed} -ne 0 ]]; then
  log "échec : topics non conformes à ${topics_file}"
  exit 1
fi
log "${count} topics conformes à ${topics_file}"
