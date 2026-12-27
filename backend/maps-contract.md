# Map integration

[OpenAPI](openapi.yaml) defines the authenticated endpoints, parameters, limits, schemas and errors. The following rules connect the web and Android clients to the [server adapters](src/main/kotlin/app/illuc/backend/maps).

## Search and pins

Read the style and capability flags from `GET /api/v1/maps/config` independently. A working basemap does not guarantee lookup or routing. Debounce autocomplete by 300 ms, cancel superseded calls and ignore late results. Use the committed search for submitted text. Keep a manual pin's coordinates when applying a reverse lookup. Place detail IDs belong to the current provider.

`/api/v1/maps/geocode` and `/api/v1/maps/autocomplete` accept optional `latitude`/`longitude` bias and optional `west`/`south`/`east`/`north` bounds (all four required together, positive spans up to five degrees per axis). When a local scope is supplied, the server retrieves a wider local candidate pool before ranking and deduplicating so local matches are not dropped by early truncation, while preserving explicit distant place queries and airport code lookups. Clients apply one shared visible search scope across map, Saved, Add stop and edit flows (explicit area or `Anywhere`, then active day city or reliable local context excluding distant departures, then trip destination), deduplicate saved and provider results, and keep typed text separate from selected place metadata so replacing a location detaches stale coordinates while renaming a visit keeps its pin.

For viewport searches, split antimeridian crossings into two requests. Bounds need positive spans of at most five degrees per axis. Preserve source metadata and credits. Time zone suggestions require an explicit choice before they affect a scheduled moment.

## Route calculation

Route geometry uses GeoJSON MultiLineString with WGS84 `[longitude, latitude]` positions. Distances are metres and durations are seconds. A calculation never changes a trip.

Route requests use `mode` (`walking`, `cycling`, `driving`) and 2–12 `waypoints`. A waypoint supplies coordinates or a `stopId`. For stop references supply `tripId` and `expectedRevision`. Coordinates and schedule protection come from the trip snapshot. Use `fixed: true` to anchor other waypoints. Each leg refers to the original zero-based waypoint indices. For an explicit `optimize: true`, the server may offer a faster routed order in `optimizationPreview`. Endpoints and fixed, timed, or booked stops stay at their original indices. Other waypoints stay between the same anchors. For itinerary stops, previews require same-day stops supplied in itinerary order and every timed or booked stop between the first and last referenced stops. The preview uses a nearest-neighbor candidate and offers it only when its routed duration improves. It can be absent if the candidate is unavailable and does not check schedule feasibility. The primary route always follows request order. Apply an accepted itinerary reorder through the existing revision-checked itinerary API.

When routing is enabled, opening an itinerary can request travel estimates automatically. Compute each leg from the previous exit to the next entrance. Split requests at missing locations, changes of mode, transport journeys or day boundaries. Share the endpoint between consecutive batches of up to twelve points. Omit the path and estimate for any leg without a result.

## Durable trip data

Follow the [trip revision and ownership rules](../ARCHITECTURE.md#follow-an-edit) for changes. Clients can read saved data and edit manual places during provider outages.

- Center on the destination when there are no itinerary points. Use it as a search bias when no more specific context exists. Keep the viewport stable during edits. Clearing the destination leaves stops, trip title and home time zone intact.
- A saved place replacement clears omitted optional fields. Adding a visit keeps the saved place and links the new stop. Use `copyNotes: true` only for an explicit one-time copy. Preserve existing metadata when an older client resends unchanged coordinates.
- Saving a named route persists ordered geometry, resolved coordinates and original stop references. Disable optimization previews for this operation. Recalculate from the saved coordinates or current stop IDs. The `savedRoutes` capability covers reads and deletion. Calculating or saving a new route requires `routing`.

## Local gateway

See [operator configuration](../docs/deployment.md#maps-and-place-providers) for selectors, privacy and defaults. Each local gateway implements the corresponding Geoapify-compatible subset without a provider key. Use `/v1/geocode/{search,autocomplete,reverse}` for geocoding, `/v2/places` and `/v2/place-details` for discovery, and `/v1/routing` for routes. Return source attribution with the data. The [regional overlay](../docs/regional-maps.md) is a working example.

## Attribution and failures

Render returned attribution wherever saved or live data appears. Keep OpenFreeMap, OpenMapTiles and OpenStreetMap credits visible. Photon and Overpass results must retain their source labels. For Geoapify results, link “Powered by Geoapify” to [Geoapify](https://www.geoapify.com/) alongside data-source credits.

The backend keeps bounded in-memory lookup caches of up to 256 entries. Provider requests have a four-second deadline (nine seconds for Overpass), with a second request possible for explicit previews. The backend accepts at most 30,000 route positions. Lookup responses can be held in memory when upstream response headers permit it (default fallback TTLs: 600 s for Photon, 1,800 s for Overpass, 60 s for Geoapify), and Overpass requests use a conservative token bucket plus viewport/radius clamping. Map write request bodies are limited to 64 KiB. Use `Retry-After` on 429, and treat 502/504 as transient and 503 as an unavailable capability. An unroutable waypoint sequence returns 422. Provider keys, private service URLs and upstream error bodies are never returned to clients.
