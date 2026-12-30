#!/usr/bin/env bash
# Service ponctuel keycloak-load-test-client (profil load, AD-10) : ajoute au realm medhead le client
# medhead-load-test et son compte de service, depuis la définition versionnée sans secret medhead-load-test.json
# (partialImport, ifResourceExists=OVERWRITE : relancé, il remplace sans doublon), puis lui donne le secret de .env.
# S'authentifie avec l'admin d'amorçage de Keycloak (KC_BOOTSTRAP_ADMIN_*). Refuse de démarrer, sans rien créer,
# si l'un des deux secrets est vide. Aucun secret n'est affiché.
set -euo pipefail

: "${MEDHEAD_KEYCLOAK_SERVER:=http://keycloak:8080/auth}"
# Nom par défaut de l'admin d'amorçage de Keycloak 26 (KC_BOOTSTRAP_ADMIN_USERNAME n'est pas fixé, voir compose.yaml).
: "${MEDHEAD_KEYCLOAK_ADMIN_USERNAME:=temp-admin}"
DEFINITION=${MEDHEAD_LOAD_TEST_DEFINITION:-/opt/medhead/medhead-load-test.json}

for variable in MEDHEAD_KEYCLOAK_ADMIN_PASSWORD MEDHEAD_KEYCLOAK_LOAD_TEST_SECRET; do
    if [ -z "${!variable:-}" ]; then
        echo "keycloak-load-test-client : $variable doit être défini dans .env (copier .env.example) ; aucun client créé." >&2
        exit 1
    fi
done

kcadm() { /opt/keycloak/bin/kcadm.sh "$@" --config /tmp/kcadm.config; }

# Mot de passe lu par kcadm dans KC_CLI_PASSWORD : jamais sur la ligne de commande.
KC_CLI_PASSWORD=$MEDHEAD_KEYCLOAK_ADMIN_PASSWORD kcadm config credentials --server "$MEDHEAD_KEYCLOAK_SERVER" \
    --realm master --user "$MEDHEAD_KEYCLOAK_ADMIN_USERNAME" >/dev/null

kcadm create partialImport -r medhead -f "$DEFINITION" >/dev/null
id=$(kcadm get clients -r medhead -q clientId=medhead-load-test --fields id --format csv --noquotes)
[ -n "$id" ] || { echo "keycloak-load-test-client : medhead-load-test absent après l'import" >&2; exit 1; }
# L'API d'administration ne remplace pas les ${} : le secret est donné après l'import, par -s.
kcadm update "clients/$id" -r medhead -s "secret=$MEDHEAD_KEYCLOAK_LOAD_TEST_SECRET"
echo "keycloak-load-test-client : client medhead-load-test prêt (realm medhead)."
