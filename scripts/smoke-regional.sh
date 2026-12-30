#!/usr/bin/env bash
# Real Illuc, gateway, PostGIS and nginx. Photon and Valhalla are HTTP fixtures.
set -euo pipefail
cd "$(dirname "$0")/.."

fixture_dir=$(mktemp -d)
export COMPOSE_PROJECT_NAME="illuc-regional-smoke-$(openssl rand -hex 6)"
export REGIONAL_DATA_DIR="$fixture_dir"
export REGIONAL_DB_PASSWORD=$(openssl rand -hex 24)
export REGIONAL_READER_PASSWORD=$(openssl rand -hex 24)
export REGIONAL_ASSETS_PORT=0
export ILLUC_IMAGE="${1:-illuc:local}"
export ILLUC_BIND=127.0.0.1 ILLUC_PORT=0 ILLUC_UPDATE_CHECKS=false
export ILLUC_MAP_GEOCODER=local ILLUC_MAP_PLACES=local ILLUC_MAP_ROUTER=local
export ILLUC_MAP_LOCAL_GEOCODER_URL=http://map-gateway:8090
export ILLUC_MAP_LOCAL_PLACES_URL=http://map-gateway:8090
export ILLUC_MAP_LOCAL_ROUTER_URL=http://map-gateway:8090
export ILLUC_MAP_STYLE_MODE=custom ILLUC_MAP_STYLE_URL=/maps/style.json
export ILLUC_MAP_STYLE_ATTRIBUTION="Fixture map"
unset ILLUC_SETUP_TOKEN ILLUC_PASSWORD DB_PASSWORD ILLUC_UPDATE_REPOSITORY ILLUC_GEOAPIFY_API_KEY

base=(docker compose --env-file /dev/null -f docker-compose.yaml -f deploy/regional/compose.yaml)
compose=("${base[@]}" -f "$fixture_dir/compose-fixture.yaml")
cleanup() {
  "${compose[@]}" down -v --rmi local >/dev/null 2>&1 || true
  rm -rf "$fixture_dir"
}
trap cleanup EXIT
trap '"${compose[@]}" logs --tail 50 app map-gateway map-db fixture-providers >&2 || true' ERR

mkdir -p "$fixture_dir/assets/tiles/0/0"
# nginx's worker must be able to read the mounted assets.
chmod 755 "$fixture_dir/assets"
cat > "$fixture_dir/compose-fixture.yaml" <<'YAML'
services:
  map-gateway:
    environment:
      PHOTON_URL: http://fixture-providers:8091
      VALHALLA_URL: http://fixture-providers:8091
  fixture-providers:
    image: python:3.13-slim
    command: ["python", "-B", "/fixtures/providers.py"]
    volumes:
      - ./scripts/fixtures/regional-providers.py:/fixtures/providers.py:ro
    networks: [map-services]
YAML

"${compose[@]}" up --build -d --wait --wait-timeout 120 app map-db map-gateway map-assets fixture-providers
cat > "$fixture_dir/places.csv" <<'CSV'
id,name,address,category,longitude,latitude,attribution
osm:node:1,Fixture Cafe,Lisbon,food,-9.13,38.71,© OpenStreetMap contributors
overture:fixture-2,Fixture %_ Cafe,Lisbon,food,-9.135,38.71,Overture Maps Foundation
osm:node:3,Out of range,Lisbon,food,-9.8,38.71,© OpenStreetMap contributors
CSV
COMPOSE_ENV_FILES=/dev/null ./scripts/import-regional-places.sh "$fixture_dir/places.csv"
sed 's/,food,/,invalid-category,/' "$fixture_dir/places.csv" > "$fixture_dir/invalid.csv"
if COMPOSE_ENV_FILES=/dev/null ./scripts/import-regional-places.sh "$fixture_dir/invalid.csv" > /dev/null 2>&1; then
  echo "error: import accepted an invalid category" >&2
  exit 1
fi
# Build one tiny vector tile from a synthetic road through the regional PostGIS.
"${base[@]}" exec -T map-db psql -X -At -U postgres -d regional -v ON_ERROR_STOP=1 <<'SQL' |
WITH features AS (
  SELECT ST_AsMVTGeom(
    ST_Transform(ST_GeomFromText('LINESTRING(-15 38.71,-5 38.71)', 4326), 3857),
    ST_TileEnvelope(0, 0, 0)
  ) AS geom
)
SELECT encode(ST_AsMVT(features, 'transportation'), 'base64') FROM features;
SQL
base64 -d > "$fixture_dir/assets/tiles/0/0/0.pbf"
test -s "$fixture_dir/assets/tiles/0/0/0.pbf"
assets="http://$("${compose[@]}" port map-assets 8080)/maps"
sed "s|https://trips.example.com/maps|$assets|" deploy/regional/style.example.json > "$fixture_dir/assets/style.json"
curl -fsS "$assets/style.json" | jq -e '.version == 8 and .sources.regional.type == "vector"' >/dev/null
curl -fsS "$assets/tiles/0/0/0.pbf" | cmp - "$fixture_dir/assets/tiles/0/0/0.pbf"

app="http://$("${compose[@]}" port app 8080)/api/v1"
setup_token=$("${compose[@]}" exec -T app cat /run/illuc-secrets/setup_token | tr -d '\r\n')
token=$(curl -fsS --json "{\"setupToken\":\"$setup_token\",\"username\":\"regional\",\"password\":\"regional-pass-123\"}" "$app/auth/setup" | jq -er .token)
auth="Authorization: Bearer $token"
curl -fsS -H "$auth" "$app/maps/config" | jq -e '
  .style.url == "/maps/style.json" and (.capabilities | .geocoding and .autocomplete and .places and .routing)' >/dev/null
# Each biased search can use both a local and a fallback provider request.
for path in geocode autocomplete; do
  curl -fsS -H "$auth" "$app/maps/$path?q=Lookout&latitude=38.71&longitude=-9.13" | jq -e '
    .results[0] | .name == "Fixture Lookout" and .metadata.source == "local"' >/dev/null
done
sleep 1
curl -fsS -H "$auth" "$app/maps/reverse?latitude=38.71&longitude=-9.13" | jq -e '
  .results[0] | .address == "Lisbon" and .metadata.attribution == ["© OpenStreetMap contributors"]' >/dev/null
curl -fsS -H "$auth" "$app/maps/places?category=food&latitude=38.71&longitude=-9.13&radiusMeters=150" | jq -e '
  [.results[].metadata.sourceId] == ["osm:node:1"]' >/dev/null
# Keep a burst of smoke requests within the backend's provider budget.
sleep 1
bounds="$app/maps/places?west=-9.15&south=38.7&east=-9.12&north=38.75"
curl -fsS -H "$auth" "$bounds&category=food" | jq -e '.results | length == 2' >/dev/null
curl -fsSG -H "$auth" --data-urlencode 'q=%_' "$bounds" | jq -e '
  [.results[].metadata.sourceId] == ["overture:fixture-2"]' >/dev/null
curl -fsSG -H "$auth" --data-urlencode 'sourceId=overture:fixture-2' "$app/maps/places/detail" | jq -e '
  .metadata.attribution == ["Overture Maps Foundation"]' >/dev/null
curl -fsS -H "$auth" --json @- "$app/routes" <<'JSON' | jq -e '
  .route.distanceMeters == 100 and .route.durationSeconds == 75
  and .route.geometry.coordinates == [[[-9.13,38.71],[-9.129,38.71]]]
  and .route.legs[0] == {fromIndex:0,toIndex:1,distanceMeters:100,durationSeconds:75}' >/dev/null
{"mode":"walking","waypoints":[{"latitude":38.71,"longitude":-9.13},{"latitude":38.71,"longitude":-9.129}]}
JSON
sleep 1
status=$(curl -sS -H "$auth" -o /dev/null -w '%{http_code}' --json @- "$app/routes" <<'JSON'
{"mode":"walking","waypoints":[{"latitude":38.71,"longitude":-9.13},{"latitude":38.71,"longitude":-9.1295}]}
JSON
)
test "$status" = 422
trip=$(curl -fsS -H "$auth" --json @- "$app/trips" <<'JSON' | jq -er '.trip.id'
{"title":"Regional Explore","destination":{"name":"Lisbon","latitude":38.71,"longitude":-9.13}}
JSON
)
curl -fsS -H "$auth" "$app/trips/$trip/explore" | jq -e '
  .partial == false and any(.results[]; .location.metadata.sourceId == "osm:node:1")' >/dev/null
echo "Regional fixture smoke checks passed."
