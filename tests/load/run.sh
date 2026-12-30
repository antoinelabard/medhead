#!/usr/bin/env bash
# Tir de charge JMeter contre une instance de recommendation-service limitée à 2 CPU et 1 Go (AD-16).
#
# Démarre le projet Compose medhead-load (profil load : jeux scenario et load-2000, remise des lits active ; profil
# observability : Prometheus et Grafana), à part de la pile de démonstration (projet medhead, jamais touchée), attend
# le relais de l'outbox puis la readiness, ajoute le client Keycloak medhead-load-test (keycloak-load-test-client, profil
# load seulement), joue tests/load/recommendation.jmx (montée puis palier) en direct dans
# Grafana, produit le rapport HTML JMeter du seul palier dans tests/load/results/<horodatage>/report/, puis supprime
# le projet (down -v), même en cas d'échec.
#
# Usage : tests/load/run.sh [--ramp-up SECONDES] [--hold SECONDES] [--rate REQ_PAR_S] [--keep]
#   --ramp-up  durée de la montée de 0 au débit visé (120 par défaut)
#   --hold     durée du palier mesuré (300 par défaut)
#   --rate     débit visé, en requêtes par seconde (800 par défaut)
#   --keep     laisse le projet medhead-load démarré pour inspection
#              (à supprimer ensuite : docker compose -p medhead-load --profile load --profile observability down -v)
set -euo pipefail

cd "$(dirname "$0")/../.."

PROJECT=medhead-load
# Secrets du profil load : secret du client medhead-load-test et mot de passe de l'admin d'amorçage de Keycloak.
SECRET_VARS=(MEDHEAD_KEYCLOAK_LOAD_TEST_SECRET MEDHEAD_KEYCLOAK_ADMIN_PASSWORD)
RELAY_TIMEOUT=180
# Jeton medhead-load-test demandé une fois (valable 1800 s) : montée + palier doivent y tenir, avec une marge.
TOKEN_LIFETIME=1800
MAX_RUN=1740
ramp_up=120
hold=300
rate=800
keep=false

usage() { sed -n '2,15p' "$0" | sed 's/^# \{0,1\}//'; }
die() { echo "run.sh : $*" >&2; exit 1; }
positive() { [[ "$2" =~ ^[1-9][0-9]*$ ]] || die "$1 attend un entier positif"; }

while [ $# -gt 0 ]; do
    case "$1" in
        --ramp-up) positive "$1" "${2:-}"; ramp_up=$2; shift 2 ;;
        --hold) positive "$1" "${2:-}"; hold=$2; shift 2 ;;
        --rate) positive "$1" "${2:-}"; rate=$2; shift 2 ;;
        --keep) keep=true; shift ;;
        -h|--help) usage; exit 0 ;;
        *) usage >&2; die "option inconnue : $1" ;;
    esac
done

[ $((ramp_up + hold)) -le $MAX_RUN ] || die "montée + palier = $((ramp_up + hold)) s : au plus $MAX_RUN s, le jeton \
medhead-load-test, demandé une fois, est valable $TOKEN_LIFETIME s. Aucun tir lancé."

# Un secret vient de l'environnement, sinon de la première ligne <VARIABLE>= de .env (sans exécuter .env, guillemets
# simples ou doubles retirés). Jamais affiché.
secret_value() {
    local variable=$1
    if [ -n "${!variable:-}" ]; then
        printf '%s' "${!variable}"
        return
    fi
    [ -f .env ] || return 0
    local value
    value=$(grep -m1 -E "^[[:space:]]*$variable=" .env || true)
    value=${value#*=}
    value=${value%$'\r'}
    if [ ${#value} -ge 2 ] && { [[ $value == \"*\" ]] || [[ $value == \'*\' ]]; }; then
        value=${value:1:${#value}-2}
    fi
    printf '%s' "$value"
}
for variable in "${SECRET_VARS[@]}"; do
    [ -n "$(secret_value "$variable")" ] \
        || die "$variable est vide : le définir dans .env (copier .env.example). Aucun tir lancé."
done

# Les variables du shell priment sur .env : jeux et remise des lits valent pour medhead-load seul. Images
# étiquetées « load » : la construction ne réétiquette pas celles de la pile de démonstration.
export MEDHEAD_HOSPITAL_REGISTRY_FIXTURES=file:/app/fixtures/scenario.json,file:/app/fixtures/load-2000.json
export MEDHEAD_HOSPITAL_REGISTRY_BED_REPLENISH=true
export MEDHEAD_IMAGE_TAG=load

compose() { docker compose -p "$PROJECT" --profile load --profile observability "$@"; }
TEST_CONTAINER=$PROJECT-jmeter-test
REPORT_CONTAINER=$PROJECT-jmeter-report

# Garde-fou : ni les secrets ni un jeton (JWT) dans les résultats, même après un échec ; sinon dossier supprimé.
results=""
secret_values() { local variable; for variable in "${SECRET_VARS[@]}"; do secret_value "$variable"; echo; done; }
leaked() {
    grep -rqF -f <(secret_values) "$results" || grep -rqE 'eyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}' "$results"
}
guard_results() {
    if [ -n "$results" ] && [ -d "$results" ] && leaked; then
        rm -rf "$results"
        echo "run.sh : secret ou jeton trouvé dans les résultats : dossier supprimé" >&2
        return 1
    fi
}

cleanup() {
    local status=$?
    trap - EXIT INT TERM
    guard_results || status=1
    docker rm -f "$TEST_CONTAINER" "$REPORT_CONTAINER" >/dev/null 2>&1 || true
    if [ "$keep" = true ]; then
        echo "Projet $PROJECT conservé (--keep). À supprimer : docker compose -p $PROJECT --profile load --profile observability down -v"
    else
        echo "Suppression du projet $PROJECT…"
        compose down -v --remove-orphans >/dev/null 2>&1 || echo "run.sh : échec de la suppression de $PROJECT" >&2
    fi
    exit "$status"
}
trap cleanup EXIT
trap 'exit 130' INT TERM

# Repart d'un projet vide : un tir précédent lancé avec --keep ne fausse pas celui-ci.
compose down -v --remove-orphans >/dev/null 2>&1 || true

echo "Construction des images (étiquette load)…"
compose build --quiet

echo "Démarrage du registre (jeux scenario et load-2000, remise des lits active)…"
compose up -d --wait --wait-timeout 300 hospital-registry

echo "Attente du relais de l'outbox vers Kafka (${RELAY_TIMEOUT} s au plus)…"
deadline=$((SECONDS + RELAY_TIMEOUT))
while :; do
    pending=$(compose exec -T postgres psql -U medhead -d medhead -tAc \
        "SELECT count(*) FROM outbox WHERE published_at IS NULL" 2>/dev/null || echo "?")
    [ "$pending" = 0 ] && break
    [ $SECONDS -ge $deadline ] && die "outbox du registre non vidée après ${RELAY_TIMEOUT} s (lignes en attente : $pending). Aucun tir lancé."
    sleep 2
done

echo "Démarrage de la supervision (Prometheus, Grafana)…"
compose up -d --wait --wait-timeout 120 grafana \
    || die "Grafana n'a pas démarré (port de 127.0.0.1 déjà pris ? choisir un autre MEDHEAD_GRAFANA_PORT dans .env, 3000 par défaut). Aucun tir lancé."
grafana_address=$(compose port grafana 3000 2>/dev/null || true)
echo "Tableau de bord en direct : http://${grafana_address:-127.0.0.1:${MEDHEAD_GRAFANA_PORT:-3000}}/d/medhead-tenue-en-charge"

echo "Démarrage de l'instance mesurée recommendation-service-load (2 CPU, 1 Go)…"
compose up -d --wait --wait-timeout 300 recommendation-service-load

# Le realm importé n'a pas le client de charge (AD-10) : le service ponctuel l'ajoute avec le secret de .env. Cet
# appel explicite fait l'ordre : jmeter est lancé avec --no-deps, son depends_on de compose.yaml ne joue pas ici.
echo "Ajout du client Keycloak medhead-load-test (profil load)…"
compose run --rm -T keycloak-load-test-client \
    || die "keycloak-load-test-client en échec : client medhead-load-test non créé. Aucun tir lancé."

results="tests/load/results/$(date -u +%Y%m%dT%H%M%SZ)"
mkdir -p "$results"
# Contexte du tir, sans variable d'environnement ni secret : la mesure dépend de la machine et de ce qui y tourne.
{
    echo "date : $(date -u +%Y-%m-%dT%H:%M:%SZ)"
    echo "commit : $(git rev-parse HEAD 2>/dev/null || echo inconnu)$(git diff --quiet HEAD 2>/dev/null || echo ' (modifications locales)')"
    echo "arguments : --ramp-up $ramp_up --hold $hold --rate $rate$([ "$keep" = true ] && echo ' --keep')"
    echo "processeurs : $(nproc)"
    echo "mémoire totale : $(awk '/^MemTotal:/ { printf "%.1f Gio", $2 / 1048576 }' /proc/meminfo)"
    echo "conteneurs en cours d'exécution :"
    docker ps --format '  {{.Names}}' | sort
} > "$results/run.txt"
echo "Tir : montée ${ramp_up} s puis palier ${hold} s à ${rate} req/s…"
compose run -d -T --no-deps --name "$TEST_CONTAINER" jmeter \
    -n -t /opt/medhead/recommendation.jmx -l /results/results.jtl -j /results/jmeter.log \
    -JrampUp="$ramp_up" -Jhold="$hold" -Jrate="$rate" \
    -Jjmeter.save.saveservice.output_format=csv -Jjmeter.save.saveservice.response_data=false \
    -Jjmeter.save.saveservice.samplerData=false -Jjmeter.save.saveservice.requestHeaders=false \
    -Jjmeter.save.saveservice.responseHeaders=false \
    -Lorg.apache.jmeter.threads=WARN >/dev/null
docker logs -f "$TEST_CONTAINER" 2>/dev/null | grep --line-buffered -E '^(summary|Tidying)' &
# Garde-fou : un service saturé fait s'accumuler les fils du modèle ouvert, et JMeter peut ne plus s'arrêter
# (limite de fils du conteneur). Au-delà de montée + palier + 3 min : StopTestNow, puis SIGTERM à la JVM, dont
# le crochet d'arrêt écrit les derniers résultats.
running() { [ "$(docker inspect -f '{{.State.Running}}' "$TEST_CONTAINER" 2>/dev/null)" = true ]; }
wait_stopped() { local until=$((SECONDS + $1)); while running && [ $SECONDS -lt $until ]; do sleep 2; done; ! running; }
deadline=$((SECONDS + ramp_up + hold + 180))
while running && [ $SECONDS -lt $deadline ]; do sleep 5; done
if running; then
    echo "run.sh : JMeter ne s'arrête pas après la fin du palier : arrêt forcé (résultats partiels)" >&2
    docker exec "$TEST_CONTAINER" /opt/jmeter/bin/stoptest.sh >/dev/null 2>&1 || true
    wait_stopped 60 || {
        docker exec "$TEST_CONTAINER" bash -c \
            'for p in /proc/[0-9]*; do [ "$(cat "$p/comm" 2>/dev/null)" = java ] && kill -TERM "${p#/proc/}"; done' \
            >/dev/null 2>&1 || true
        wait_stopped 60 || docker kill "$TEST_CONTAINER" >/dev/null 2>&1 || true
    }
fi
wait || true
[ "$(docker inspect -f '{{.State.ExitCode}}' "$TEST_CONTAINER" 2>/dev/null)" = 0 ] \
    || echo "run.sh : JMeter a terminé en erreur, voir $results/jmeter.log" >&2
docker cp "$TEST_CONTAINER:/results/results.jtl" "$results/results.jtl" >/dev/null 2>&1 \
    || die "aucun résultat produit par JMeter"
docker cp "$TEST_CONTAINER:/results/jmeter.log" "$results/jmeter.log" >/dev/null 2>&1 || true
docker rm "$TEST_CONTAINER" >/dev/null 2>&1 || true

# Instance mesurée tuée (mémoire), redémarrée ou arrêtée pendant le tir : mesure invalide, rapport produit quand même.
instance_problem=""
instance_id=$(compose ps -a -q recommendation-service-load 2>/dev/null | head -n 1)
if [ -z "$instance_id" ]; then
    instance_problem="instance mesurée introuvable"
else
    IFS=' ' read -r oom_killed restarts instance_running <<<"$(docker inspect \
        -f '{{.State.OOMKilled}} {{.RestartCount}} {{.State.Running}}' "$instance_id")"
    [ "$oom_killed" = true ] && instance_problem="instance mesurée tuée faute de mémoire (OOMKilled)"
    [ "$restarts" != 0 ] && instance_problem="${instance_problem:+$instance_problem ; }instance mesurée redémarrée $restarts fois"
    [ "$instance_running" = true ] || instance_problem="${instance_problem:+$instance_problem ; }instance mesurée arrêtée"
fi
[ -z "$instance_problem" ] || echo "run.sh : $instance_problem" >&2

# Jeton : demandé une fois en setUp ; un refus arrête le tir, sans rapport trompeur.
token=$(awk -F, '$3 == "token" { print $1 "," $2 "," $4 "," $8; exit }' "$results/results.jtl")
[ -n "$token" ] || die "aucune demande de jeton dans les résultats ($results/jmeter.log)"
IFS=, read -r token_start _ token_code token_success <<<"$token"
[ "$token_success" = true ] \
    || die "jeton medhead-load-test refusé ou indisponible (réponse : $token_code) : tir arrêté, aucun rapport."

# Jeton refusé par l'instance mesurée (401/403) : le plan arrête le tir au premier refus.
rejected=$(awk -F, '$3 ~ /^recommendation/ && ($4 == "401" || $4 == "403") { print $4; exit }' "$results/results.jtl")
[ -z "$rejected" ] \
    || die "jeton medhead-load-test refusé par recommendation-service-load (HTTP $rejected) : tir arrêté, aucun rapport."
grep -q ',recommendation' "$results/results.jtl" \
    || die "aucune requête de recommandation jouée ($results/jmeter.log) : aucun rapport."

# Rapport du palier seul, demande de jeton écartée. Le modèle ouvert compte son calendrier depuis le début du test
# (début de la demande de jeton en setUp), pas depuis la fin du setUp ni depuis la première requête : les arrivées
# en retard pendant le setUp partent aussitôt. Le palier va donc de ce début + montée à ce début + montée + palier.
hold_start=$(( (token_start + 999) / 1000 + ramp_up ))
hold_end=$(( hold_start + hold - 1 ))
compose run -T --no-deps --name "$REPORT_CONTAINER" jmeter \
    -g /results/results.jtl -o /results/report -j /results/report.log \
    -Jjmeter.reportgenerator.start_date="$(date -u -d "@$hold_start" +%Y%m%d%H%M%S)" \
    -Jjmeter.reportgenerator.end_date="$(date -u -d "@$hold_end" +%Y%m%d%H%M%S)" \
    -Jjmeter.reportgenerator.sample_filter='^recommendation.*' \
    -Jjmeter.reportgenerator.report_title="MedHead : palier de ${hold} s à ${rate} req/s" \
    -Jjmeter.reportgenerator.apdex_satisfied_threshold=200 \
    -Jjmeter.reportgenerator.apdex_tolerated_threshold=500 \
    >/dev/null || {
        docker cp "$REPORT_CONTAINER:/results/report.log" "$results/report.log" >/dev/null 2>&1 || true
        die "génération du rapport en échec ($results/report.log)"
    }
docker cp "$REPORT_CONTAINER:/results/report" "$results/report" >/dev/null

guard_results || exit 1

# Résumé du palier, depuis statistics.json du rapport. Critère : débit visé atteint à 5 % près, palier complet (au
# moins 90 % de palier × débit), p99 < 200 ms, erreurs < 1 %, aucune réponse degraded, moins de 1 % de
# not-requested, instance mesurée ni tuée ni redémarrée. La ligne Total compte aussi degraded et not-requested.
awk -v rate="$rate" -v hold="$hold" -v instance="$instance_problem" '
    /^  "[^"]+" : \{/ { split($0, q, "\""); name = q[2] }
    /"sampleCount"/ { gsub(/[ ,]/, "", $3); count[name] = $3 + 0 }
    /"errorPct"/ { gsub(/[ ,]/, "", $3); errors[name] = $3 + 0 }
    /"throughput"/ { gsub(/[ ,]/, "", $3); throughput[name] = $3 + 0 }
    /"pct2ResTime"/ { gsub(/[ ,]/, "", $3); p95[name] = $3 + 0 }
    /"pct3ResTime"/ { gsub(/[ ,]/, "", $3); p99[name] = $3 + 0 }
    function fail(reason) { reasons = reasons (reasons == "" ? "" : " ; ") reason }
    END {
        if (!("Total" in count) || count["Total"] == 0) {
            print "run.sh : statistics.json sans entrée Total ou sans requête au palier" > "/dev/stderr"
            exit 2
        }
        total = count["Total"]
        degraded = count["recommendation-degraded"] + count["recommendation-degraded-not-requested"]
        notreq = count["recommendation-not-requested"] + count["recommendation-degraded-not-requested"]
        notreqPct = 100 * notreq / total
        printf "Palier (Total, degraded et not-requested compris) : %d requêtes, débit %.1f req/s (visé %d), p95 %.1f ms, p99 %.1f ms, erreurs %.2f %%\n", \
            total, throughput["Total"], rate, p95["Total"], p99["Total"], errors["Total"]
        if ("recommendation" in count)
            printf "Réponses nominales (recommendation) : %d, p95 %.1f ms, p99 %.1f ms\n", \
                count["recommendation"], p95["recommendation"], p99["recommendation"]
        else
            print "Réponses nominales (recommendation) : aucune"
        printf "Réponses degraded : %d ; not-requested : %d (%.2f %%)\n", degraded, notreq, notreqPct
        if (total < 0.9 * hold * rate) {
            printf "Attention : palier incomplet, %d requêtes pour %d attendues (arrêt précoce ?)\n", total, hold * rate
            fail("palier incomplet")
        }
        if (throughput["Total"] < 0.95 * rate) fail("débit visé non atteint")
        if (p99["Total"] >= 200) fail("p99 >= 200 ms")
        if (errors["Total"] >= 1) fail("erreurs >= 1 %")
        if (degraded > 0) fail("réponses degraded")
        if (notreqPct >= 1) fail("not-requested >= 1 %")
        if (instance != "") fail(instance)
        print reasons == "" ? "Critère tenu : débit visé atteint, palier complet, p99 < 200 ms, erreurs < 1 %, aucune degraded, not-requested < 1 %." \
                            : "Critère NON tenu : " reasons "."
    }' "$results/report/statistics.json" || die "résumé impossible ($results/report/statistics.json)"
echo "Rapport : $results/report/index.html"
