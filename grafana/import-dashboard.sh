#!/usr/bin/env bash
# Creates or updates the dashboard. Override GRAFANA_URL, GRAFANA_USER, GRAFANA_PASSWORD as needed.
set -euo pipefail
url="${GRAFANA_URL:-http://localhost:3001}"

for file in "$(dirname "$0")"/dashboards/*.json; do
  { printf '{"overwrite":true,"dashboard":'; cat "$file"; printf '}'; } |
    curl --fail-with-body -sS -u "${GRAFANA_USER:-admin}:${GRAFANA_PASSWORD:-admin}" \
      -H 'Content-Type: application/json' --data-binary @- "$url/api/dashboards/db"
  printf '\nImported: %s\n' "$file"
done
printf 'Open %s/d/uptime\n' "$url"
