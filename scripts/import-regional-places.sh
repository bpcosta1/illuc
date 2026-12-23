#!/usr/bin/env bash
# Replace the regional discovery catalog atomically. Requires a prepared CSV.
set -euo pipefail

if [[ $# != 1 || ! -r $1 ]]; then
  echo "Usage: $0 PATH_TO_NORMALIZED_PLACES.csv" >&2
  exit 2
fi
root=$(cd "$(dirname "$0")/.." && pwd)
docker compose -f "$root/docker-compose.yaml" -f "$root/deploy/regional/compose.yaml" \
  exec -T map-db psql -X -U postgres -d regional -v ON_ERROR_STOP=1 --single-transaction \
  -c 'LOCK TABLE regional_places IN SHARE ROW EXCLUSIVE MODE' \
  -c 'DELETE FROM regional_places' \
  -c '\copy regional_places (id,name,address,category,longitude,latitude,attribution) FROM STDIN WITH (FORMAT csv, HEADER MATCH)' \
  -c 'ANALYZE regional_places' < "$1"
