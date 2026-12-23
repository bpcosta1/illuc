#!/usr/bin/env bash
# Exercise Illuc's zero-config first start, persistence across restarts, env
# password override, and explicit-credential first start in isolated Compose projects.
set -euo pipefail
cd "$(dirname "$0")/.."

export ILLUC_IMAGE="${1:-illuc:local}"
export ILLUC_BIND=127.0.0.1
export ILLUC_PORT=0
export ILLUC_UPDATE_CHECKS=false

# Ensure ambient shell secrets never contaminate the zero-config test.
unset ILLUC_PASSWORD DB_PASSWORD ILLUC_UPDATE_REPOSITORY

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
  "${compose_explicit[@]}" logs --tail 100 >&2 || true
}
trap cleanup EXIT
trap on_error ERR

echo "[1/4] Testing zero-config first start (no .env, auto-generated persisted credentials)..."
"${compose_zero[@]}" up -d --wait --wait-timeout 120

app_uid=$("${compose_zero[@]}" exec -T app id -u | tr -d '\r\n')
test "$app_uid" = "10001"

app_image_env=$("${compose_zero[@]}" exec -T app sh -c 'tr "\0" "\n" < /proc/1/environ | sed -n "s/^ILLUC_IMAGE=//p"')
test "$app_image_env" = "$ILLUC_IMAGE"

app_repo_env=$("${compose_zero[@]}" exec -T app sh -c 'tr "\0" "\n" < /proc/1/environ | sed -n "s/^ILLUC_UPDATE_REPOSITORY=//p"')
test -n "$app_repo_env"

generated_password=$("${compose_zero[@]}" exec -T app cat /run/illuc-secrets/instance_password | tr -d '\r\n')
test "${#generated_password}" -ge 24

# Generated credentials must never be printed into container logs.
if "${compose_zero[@]}" logs init app db | grep -Fq "$generated_password"; then
  echo "error: generated instance password leaked into container logs" >&2
  exit 1
fi

url="http://$("${compose_zero[@]}" port app 8080)"
curl -fsS "$url/health" > /dev/null
html=$(curl -fsS "$url/")
grep -qi '<!doctype html' <<< "$html"

if [[ "${BROWSER_TEST:-0}" == 1 ]]; then
  ILLUC_TEST_URL="$url" ILLUC_PASSWORD="$generated_password" node web/scripts/browser.ts
fi

api="$url/api/v1"
curl -fsS "$api/info" | jq -e '.apiVersions | index("v1") != null' > /dev/null
token=$(curl -fsS --json "{\"password\":\"$generated_password\"}" "$api/auth/login" | jq -er '.token')
auth="Authorization: Bearer $token"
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
  .days[0].stops[0] | .end.timeZone == "Asia/Tokyo" and .bookings[0].referenceCode == "ILLUC1"' > /dev/null
curl -fsS -H "$auth" -X POST "$api/auth/logout" > /dev/null
status=$(curl -sS -H "$auth" -o /dev/null -w '%{http_code}' "$api/trips")
test "$status" = 401

echo "[2/4] Testing credential and data persistence across down/up..."
"${compose_zero[@]}" down
"${compose_zero[@]}" up -d --wait --wait-timeout 120
url="http://$("${compose_zero[@]}" port app 8080)"
api="$url/api/v1"
token=$(curl -fsS --json "{\"password\":\"$generated_password\"}" "$api/auth/login" | jq -er '.token')
curl -fsS -H "Authorization: Bearer $token" "$api/trips/$trip/snapshot" | jq -e '.trip.title == "Lisbon to Tokyo"' > /dev/null

echo "[3/4] Testing ILLUC_PASSWORD env override while preserving persisted DB_PASSWORD..."
override_password=$(openssl rand -hex 24)
ILLUC_PASSWORD="$override_password" "${compose_zero[@]}" up -d --wait --wait-timeout 120
url="http://$("${compose_zero[@]}" port app 8080)"
api="$url/api/v1"
old_status=$(curl -sS --json "{\"password\":\"$generated_password\"}" -o /dev/null -w '%{http_code}' "$api/auth/login")
test "$old_status" = 401
token=$(curl -fsS --json "{\"password\":\"$override_password\"}" "$api/auth/login" | jq -er '.token')
curl -fsS -H "Authorization: Bearer $token" "$api/trips/$trip/snapshot" | jq -e '.trip.title == "Lisbon to Tokyo"' > /dev/null

"${compose_zero[@]}" down -v

echo "[4/4] Testing explicit DB_PASSWORD and ILLUC_PASSWORD on first start..."
explicit_app_pw=$(openssl rand -hex 24)
explicit_db_pw=$(openssl rand -hex 24)
ILLUC_PASSWORD="$explicit_app_pw" DB_PASSWORD="$explicit_db_pw" \
  "${compose_explicit[@]}" up -d --wait --wait-timeout 120
url="http://$("${compose_explicit[@]}" port app 8080)"
api="$url/api/v1"
token=$(curl -fsS --json "{\"password\":\"$explicit_app_pw\"}" "$api/auth/login" | jq -er '.token')
curl -fsS -H "Authorization: Bearer $token" "$api/trips" | jq -e '.trips | type == "array"' > /dev/null
"${compose_explicit[@]}" down -v

echo "All smoke checks passed."
