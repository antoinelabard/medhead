#!/usr/bin/env bash
# Crée ou met à jour le ruleset Gitflow (main et develop : PR obligatoire, CI verte requise sur une branche
# à jour, ni push forcé ni suppression, aucun contournement) à partir de gitflow.json, et active l'auto-merge
# du dépôt : une PR programmée par « gh pr merge --auto » n'est fusionnée qu'une fois les checks requis verts.
# Prérequis : gh authentifié avec les droits d'administration du dépôt, et jq.
# Usage : .github/rulesets/apply.sh [owner/repo]   (défaut : dépôt du répertoire courant)
set -euo pipefail

ruleset_file="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/gitflow.json"
repo="${1:-$(gh repo view --json nameWithOwner --jq .nameWithOwner)}"
name="$(jq -r .name "${ruleset_file}")"

existing_id="$(gh api --paginate "repos/${repo}/rulesets" --jq ".[] | select(.name == \"${name}\") | .id")"

if [[ -n "${existing_id}" ]]; then
  gh api --method PUT "repos/${repo}/rulesets/${existing_id}" --input "${ruleset_file}" --jq '"Ruleset mis à jour : \(.name) (#\(.id))"'
else
  gh api --method POST "repos/${repo}/rulesets" --input "${ruleset_file}" --jq '"Ruleset créé : \(.name) (#\(.id))"'
fi

gh api --method PATCH "repos/${repo}" -F allow_auto_merge=true --jq '"Auto-merge : \(.allow_auto_merge)"'

echo "Règles actives sur develop :"
gh api "repos/${repo}/rules/branches/develop" --jq '.[].type'
