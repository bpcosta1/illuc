#!/usr/bin/env bash
# Run from smoke.sh on its isolated, provider-disabled restart.
set -euo pipefail

trip_api="${1:?expected a trip API URL}"
auth="Authorization: Bearer ${ILLUC_SMOKE_TOKEN:?expected a smoke session}"
viewer="Authorization: Bearer ${ILLUC_SMOKE_GUEST:?expected a viewer session}"
revision=$(curl -fsS -H "$auth" "$trip_api/snapshot" | jq -er '.trip.revision')
place=$(curl -fsS -H "$auth" --json @- "$trip_api/saved-places" <<JSON | jq -er '.savedPlace.id'
{
  "expectedRevision": $revision,
  "location": {"name": "Garden picnic", "latitude": 38.712, "longitude": -9.131}
}
JSON
)

key=$(curl -fsS -H "$auth" "$trip_api/explore" | jq -er --arg place "$place" '
  .results[] | select(.savedPlaceId == $place and .section == "saved" and .dismissed == false) | .key')
for dismissed in true false; do
  body=$(jq -nc --arg key "$key" --argjson state "$dismissed" '{key: $key, dismissed: $state}')
  curl -fsS -X PUT -H "$viewer" --json "$body" "$trip_api/explore/dismissal" >/dev/null
  curl -fsS -H "$auth" "$trip_api/explore" | jq -e --arg key "$key" '
    any(.results[]; .key == $key and .dismissed == false)' >/dev/null
  curl -fsS -H "$viewer" "$trip_api/explore" | jq -e --arg key "$key" --argjson state "$dismissed" '
    any(.results[]; .key == $key and .dismissed == $state)' >/dev/null
done

# Personal preferences must leave the saved-place revision valid. Use the empty
# day from smoke.sh to verify the same anchored query and write as both editors.
after=$(curl -fsS -H "$auth" --json @- "$trip_api/stops" <<JSON | jq -er '.stop.id'
{
  "expectedRevision": $((revision + 1)), "dayDate": "2027-04-06", "title": "Tile Museum",
  "start": {"date":"2027-04-06","time":"10:30","timeZone":"Europe/Lisbon"}, "durationMinutes": 76,
  "location": {"name":"Tile Museum","latitude":38.725,"longitude":-9.113}
}
JSON
)
before=$(curl -fsS -H "$auth" --json @- "$trip_api/stops" <<JSON | jq -er '.stop.id'
{
  "expectedRevision": $((revision + 2)), "dayDate": "2027-04-06", "title": "Castle tour",
  "start": {"date":"2027-04-06","time":"15:00","timeZone":"Europe/Lisbon"},
  "location": {"name":"Castle tour","latitude":38.716,"longitude":-9.133},
  "bookingChanges": {"create":[{"referenceCode":"CASTLE"}]}
}
JSON
)
gap="$trip_api/explore?date=2027-04-06&afterStopId=$after&beforeStopId=$before"
suggestion=$(curl -fsS -H "$auth" "$gap" | jq -ec --arg key "$key" '
  .results[] | select(.key == $key and .detourMeters >= 0)')
body=$(jq -nc --argjson suggestion "$suggestion" --argjson revision "$((revision + 3))" '{
  expectedRevision: $revision, dayDate: "2027-04-06", position: 1, title: $suggestion.location.name,
  savedPlaceId: $suggestion.savedPlaceId, location: $suggestion.location, durationMinutes: 60,
  start: {date:"2027-04-06",time:"11:56",timeZone:"Europe/Lisbon"}
}')
curl -fsS -H "$auth" --json "$body" "$trip_api/stops" |
  jq -e --arg after "$after" --arg before "$before" --arg place "$place" '
    .snapshot.days[] | select(.date == "2027-04-06") | .stops |
    length == 3 and .[0].id == $after and .[1].savedPlaceId == $place and .[1].durationMinutes == 60
    and .[2].id == $before and .[2].start.time == "15:00" and .[2].bookings[0].referenceCode == "CASTLE"' >/dev/null
test "$(curl -sS -H "$auth" --json "$body" "$trip_api/stops" -o /dev/null -w '%{http_code}')" = 409
curl -fsS -H "$auth" "$trip_api/explore" | jq -e --arg key "$key" '
  all(.results[]; .key != $key)' >/dev/null
