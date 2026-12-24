#!/usr/bin/env bash
# Exercise Illuc's zero-config first start, one-time initial admin setup,
# multi-user trip privacy/sharing, persistence across restarts, explicit setup
# token override, and map configuration in isolated Compose projects.
set -euo pipefail
cd "$(dirname "$0")/.."

export ILLUC_IMAGE="${1:-illuc:local}"
export ILLUC_BIND=127.0.0.1
export ILLUC_PORT=0
export ILLUC_UPDATE_CHECKS=false

# Ensure ambient shell secrets never contaminate the zero-config test.
unset ILLUC_SETUP_TOKEN ILLUC_PASSWORD DB_PASSWORD ILLUC_UPDATE_REPOSITORY
unset ILLUC_GEOAPIFY_API_KEY ILLUC_MAP_STYLE_MODE ILLUC_MAP_STYLE_URL ILLUC_MAP_STYLE_ATTRIBUTION
unset ILLUC_MAP_GEOCODER ILLUC_MAP_PLACES ILLUC_MAP_ROUTER
unset ILLUC_MAP_LOCAL_GEOCODER_URL ILLUC_MAP_LOCAL_PLACES_URL ILLUC_MAP_LOCAL_ROUTER_URL

project_zero="illuc-test-$(openssl rand -hex 6)"
project_explicit="illuc-test-env-$(openssl rand -hex 6)"

compose_zero=(docker compose --env-file /dev/null -f docker-compose.yaml -p "$project_zero")
compose_explicit=(docker compose --env-file /dev/null -f docker-compose.yaml -p "$project_explicit")

cleanup() {
  "${compose_zero[@]}" down -v >/dev/null 2>&1 || true
  "${compose_explicit[@]}" down -v >/dev/null 2>&1 || true
}
on_error() {
  echo "=== zero-config logs ===" >&2
  "${compose_zero[@]}" logs --tail 100 >&2 || true
  echo "=== explicit-env logs ===" >&2
  "${compose_explicit[@]}" logs --tail 100 |
    sed -E 's/illuc-smoke-sentinel-[0-9a-f]{24}/[redacted]/g' >&2 || true
}
trap cleanup EXIT
trap on_error ERR

echo "[1/4] Testing zero-config first start, one-time setup, and private trip isolation..."
"${compose_zero[@]}" up -d --wait --wait-timeout 120

app_uid=$("${compose_zero[@]}" exec -T app id -u | tr -d '\r\n')
test "$app_uid" = "10001"

app_image_env=$("${compose_zero[@]}" exec -T app sh -c 'tr "\0" "\n" < /proc/1/environ | sed -n "s/^ILLUC_IMAGE=//p"')
test "$app_image_env" = "$ILLUC_IMAGE"

app_repo_env=$("${compose_zero[@]}" exec -T app sh -c 'tr "\0" "\n" < /proc/1/environ | sed -n "s/^ILLUC_UPDATE_REPOSITORY=//p"')
test -n "$app_repo_env"

generated_setup_token=$("${compose_zero[@]}" exec -T app cat /run/illuc-secrets/setup_token | tr -d '\r\n')
test "${#generated_setup_token}" -ge 24

# Generated credentials must never be printed into container logs.
if "${compose_zero[@]}" logs init app db | grep -F -- "$generated_setup_token" >/dev/null; then
  echo "error: generated setup token leaked into container logs" >&2
  exit 1
fi

url="http://$("${compose_zero[@]}" port app 8080)"
curl -fsS "$url/health" > /dev/null
html=$(curl -fsS "$url/")
grep -qi '<!doctype html' <<< "$html"

api="$url/api/v1"
curl -fsS "$api/info" | jq -e '
  (.apiVersions | index("v1") != null)
  and .authMode == "accounts"
  and .singleHousehold == false
  and .needsSetup == true
  and .registrationMode == "invite_only"' > /dev/null

admin_user="admin"
admin_pw="smoke-admin-$(openssl rand -hex 8)"

if [[ "${BROWSER_TEST:-0}" == 1 ]]; then
  ILLUC_TEST_URL="$url" ILLUC_SETUP_TOKEN="$generated_setup_token" \
    ILLUC_ADMIN_USERNAME="$admin_user" ILLUC_ADMIN_PASSWORD="$admin_pw" \
    node web/scripts/browser.ts
else
  curl -fsS --json "{\"setupToken\":\"$generated_setup_token\",\"username\":\"$admin_user\",\"displayName\":\"Smoke Admin\",\"password\":\"$admin_pw\"}" \
    "$api/auth/setup" | jq -e '.user.username == "admin" and .user.role == "admin"' > /dev/null
fi

# Setup is strictly one-time.
curl -fsS "$api/info" | jq -e '.needsSetup == false' > /dev/null
replay_status=$(curl -sS --json "{\"setupToken\":\"$generated_setup_token\",\"username\":\"other\",\"password\":\"other-password-123\"}" \
  -o /dev/null -w '%{http_code}' "$api/auth/setup")
test "$replay_status" = 409

token=$(curl -fsS --json "{\"username\":\"$admin_user\",\"password\":\"$admin_pw\"}" "$api/auth/login" | jq -er '.token')
auth="Authorization: Bearer $token"
status=$(curl -sS -o /dev/null -w '%{http_code}' "$api/maps/config")
test "$status" = 401
curl -fsS -H "$auth" "$api/maps/config" | jq -e '
  .style.mode == "openfreemap" and .style.url == "https://tiles.openfreemap.org/styles/liberty"
  and (.style.attribution | length > 0) and
  (.capabilities | .manualPins and .savedPlaces and .savedRoutes
   and .geocoding and .autocomplete and .reverseGeocoding and .places and .placeDetails
   and ([.routing, .optimizationPreview] | all(. == false)))' > /dev/null
status=$(curl -sS -H "$auth" --json '{"mode":"walking","waypoints":[{"latitude":38.711,"longitude":-9.13},{"latitude":38.72,"longitude":-9.14}]}' -o /dev/null -w '%{http_code}' "$api/routes")
test "$status" = 503

trip=$(curl -fsS -H "$auth" --json '{"title":"Lisbon to Tokyo"}' "$api/trips" | jq -er '.trip.id')
curl -fsS -H "$auth" --json @- "$api/trips/$trip/stops" <<'JSON' | jq -e '.snapshot.trip.revision == 2' > /dev/null
{
  "expectedRevision": 1, "category": "flight", "title": "Overnight flight",
  "dayDate": "2027-04-04",
  "start": {"date":"2027-04-04","time":"17:15","timeZone":"Europe/Lisbon"},
  "end": {"date":"2027-04-05","time":"16:20","timeZone":"Asia/Tokyo"},
  "bookings": [{"referenceCode":"ILLUC1"}]
}
JSON
curl -fsS -H "$auth" "$api/trips/$trip/snapshot" | jq -e '
  .trip.role == "owner" and
  (.days[0].stops[0] | .end.timeZone == "Asia/Tokyo" and .bookings[0].referenceCode == "ILLUC1")' > /dev/null

place=$(curl -fsS -H "$auth" --json @- "$api/trips/$trip/saved-places" <<'JSON' | jq -er '
  select(.snapshot.trip.revision == 3 and .savedPlace.location.name == "Manual pin") | .savedPlace.id'
{
  "expectedRevision": 2,
  "location": {"name": "Manual pin", "latitude": 38.711, "longitude": -9.13},
  "notes": "Sunset"
}
JSON
)
stop=$(curl -fsS -H "$auth" --json '{"expectedRevision":3,"dayDate":"2027-04-04","category":"activity"}' \
  "$api/trips/$trip/saved-places/$place/add-to-itinerary" | jq -er --arg place "$place" '
  select(.snapshot.trip.revision == 4 and .snapshot.savedPlaces[0].id == $place) | .stop.id')

# Verify registration invitation + private trip isolation + trip-scoped sharing.
standalone_invite=$(curl -fsS -H "$auth" --json '{"expiresInDays":7,"note":"Smoke invite"}' "$api/admin/invitations" | jq -er '.token')
guest_pw="smoke-guest-$(openssl rand -hex 8)"
guest_token=$(curl -fsS --json "{\"username\":\"guest\",\"displayName\":\"Guest Traveler\",\"password\":\"$guest_pw\"}" \
  "$api/invitations/$standalone_invite/accept" | jq -er '.token')
guest_auth="Authorization: Bearer $guest_token"

# Guest cannot see Admin's private trip.
guest_status=$(curl -sS -H "$guest_auth" -o /dev/null -w '%{http_code}' "$api/trips/$trip")
test "$guest_status" = 404
curl -fsS -H "$guest_auth" "$api/trips" | jq -e '.trips | length == 0' > /dev/null

# Admin shares trip with guest as viewer -> guest can read, cannot edit (403).
curl -fsS -H "$auth" --json '{"username":"guest","role":"viewer"}' "$api/trips/$trip/members" | jq -e '.role == "viewer"' > /dev/null
curl -fsS -H "$guest_auth" "$api/trips/$trip" | jq -e '.trip.role == "viewer" and .trip.memberCount == 2' > /dev/null
viewer_edit_status=$(curl -sS -H "$guest_auth" -X PATCH --json '{"expectedRevision":5,"title":"Blocked"}' \
  -o /dev/null -w '%{http_code}' "$api/trips/$trip")
test "$viewer_edit_status" = 403

curl -fsS -H "$auth" -X POST "$api/auth/logout" > /dev/null
status=$(curl -sS -H "$auth" -o /dev/null -w '%{http_code}' "$api/trips")
test "$status" = 401

echo "[2/4] Testing persistence across down/up with maps disabled..."
"${compose_zero[@]}" down
ILLUC_MAP_STYLE_MODE=disabled ILLUC_MAP_GEOCODER=disabled ILLUC_MAP_PLACES=disabled "${compose_zero[@]}" up -d --wait --wait-timeout 120
url="http://$("${compose_zero[@]}" port app 8080)"
api="$url/api/v1"
curl -fsS "$api/info" | jq -e '.needsSetup == false' > /dev/null
token=$(curl -fsS --json "{\"username\":\"$admin_user\",\"password\":\"$admin_pw\"}" "$api/auth/login" | jq -er '.token')
auth="Authorization: Bearer $token"
curl -fsS -H "$auth" "$api/maps/config" | jq -e '
  .style.mode == "disabled" and .style.url == null
  and .capabilities.manualPins and .capabilities.savedPlaces
  and (.capabilities.geocoding == false) and (.capabilities.places == false)' > /dev/null
status=$(curl -sS -H "$auth" -o /dev/null -w '%{http_code}' "$api/maps/geocode?q=Lisbon")
test "$status" = 503
curl -fsS -H "$auth" "$api/trips/$trip/snapshot" | jq -e --arg place "$place" --arg stop "$stop" '
  .trip.title == "Lisbon to Tokyo" and .trip.revision == 5
  and (.savedPlaces[] | select(.id == $place) | .notes == "Sunset"
       and .location == {"name":"Manual pin","latitude":38.711,"longitude":-9.13})
  and (.days[].stops[] | select(.id == $stop) | .title == "Manual pin" and .notes == "Sunset"
       and .location == {"name":"Manual pin","latitude":38.711,"longitude":-9.13})' > /dev/null

echo "[3/4] Testing restart without setup token once initialized..."
"${compose_zero[@]}" up -d --wait --wait-timeout 120
url="http://$("${compose_zero[@]}" port app 8080)"
api="$url/api/v1"
token=$(curl -fsS --json "{\"username\":\"$admin_user\",\"password\":\"$admin_pw\"}" "$api/auth/login" | jq -er '.token')
curl -fsS -H "Authorization: Bearer $token" "$api/trips/$trip/snapshot" | jq -e '.trip.title == "Lisbon to Tokyo"' > /dev/null

"${compose_zero[@]}" down -v

echo "[4/4] Testing explicit setup token, explicit DB password, and independent map overrides..."
explicit_setup_token=$(openssl rand -hex 24)
explicit_db_pw=$(openssl rand -hex 24)
fake_key="illuc-smoke-sentinel-$(openssl rand -hex 12)"
local_gateway=http://internal-map-smoke.invalid:8090
ILLUC_SETUP_TOKEN="$explicit_setup_token" DB_PASSWORD="$explicit_db_pw" \
  ILLUC_GEOAPIFY_API_KEY="$fake_key" \
  ILLUC_MAP_STYLE_MODE=custom ILLUC_MAP_STYLE_URL=/maps/style.json ILLUC_MAP_STYLE_ATTRIBUTION="Fixture map" \
  ILLUC_MAP_GEOCODER=local ILLUC_MAP_LOCAL_GEOCODER_URL="$local_gateway" ILLUC_MAP_ROUTER=disabled \
  "${compose_explicit[@]}" up -d --wait --wait-timeout 120
url="http://$("${compose_explicit[@]}" port app 8080)"
api="$url/api/v1"
token=$(curl -fsS --json "{\"setupToken\":\"$explicit_setup_token\",\"username\":\"operator\",\"password\":\"operator-pass-123\"}" \
  "$api/auth/setup" | jq -er '.token')
curl -fsS -H "Authorization: Bearer $token" "$api/trips" | jq -e '.trips | type == "array"' > /dev/null
# Configuration is sufficient to check key-based capability selection. Never
# invoke a hosted provider with this synthetic key.
map_config=$(curl -fsS -H "Authorization: Bearer $token" "$api/maps/config")
html=$(curl -fsS "$url/")
explicit_logs=$("${compose_explicit[@]}" logs --no-color)
jq -e '
  .style == {mode:"custom", url:"/maps/style.json", attribution:["Fixture map"]}
  and (.capabilities | .geocoding and .autocomplete and .reverseGeocoding
       and .places and .placeDetails and (.routing == false))' <<< "$map_config" > /dev/null
for private in "$fake_key" "$local_gateway" "$explicit_setup_token"; do
  if grep -Fq "$private" <<< "$map_config" ||
     grep -Fq "$private" <<< "$html" ||
     grep -Fq "$private" <<< "$explicit_logs"; then
    echo "error: private configuration or setup token leaked into a response or container logs" >&2
    exit 1
  fi
done
"${compose_explicit[@]}" down -v

echo "All smoke checks passed."
