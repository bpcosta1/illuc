# Maps API

All endpoints below use the existing Bearer session and the `/api/v1` prefix. See [OpenAPI](openapi.yaml) for schemas and error responses. Coordinates use WGS84. Route geometry uses GeoJSON MultiLineString with `[longitude, latitude]` positions. Distances are metres and durations are seconds.

| Request | Behaviour |
| --- | --- |
| `GET /maps/config` | Returns `style` (`mode`, optional `url`, `attribution`) and boolean `capabilities`. Use the flags to enable individual controls. |
| `GET /maps/geocode?q=...` | Committed address or named place search. Optional `latitude` and `longitude` bias. |
| `GET /maps/autocomplete?q=...` | Typeahead. Same bias parameters. Debounce 300 ms, cancel superseded calls, and ignore late results. |
| `GET /maps/reverse?latitude=...&longitude=...` | Address and IANA time zone suggestions near a point, where available. Keep the original coordinates when annotating a manual pin. |
| `GET /maps/places?category=food&latitude=...&longitude=...&radiusMeters=...` | Search by `category`, `q`, or both. Provide either a circle or `west,south,east,north` as four separate query parameters. |
| `GET /maps/places/detail?sourceId=...` | Details by the opaque source ID from a result. The ID is scoped to the current provider. |
| `POST /routes` | Calculates the ordered route and optionally returns a separate optimization preview. This endpoint never writes to the trip. |

Searches return `{results: Location[]}`. The text limit is 160 characters (minimum two); `limit` defaults to 8, max 20. Reverse defaults to 1, max 5. POI categories are `food`, `lodging`, `sights`, `shopping`, `transport`, `outdoors`. Circle radius is 1–25,000 m, default 2,000. Bounds must have positive spans up to 5 degrees per axis and cannot cross the antimeridian. Split crossing viewports into two queries.

Route requests use `mode` (`walking`, `cycling`, `driving`) and 2–12 `waypoints`. A waypoint supplies coordinates or a `stopId`. For stop references supply `tripId` and `expectedRevision`. Coordinates and schedule protection come from the trip snapshot. Use `fixed: true` to anchor other waypoints. Each leg refers to the original zero-based waypoint indices. For an explicit `optimize: true`, the server may offer a faster routed order in `optimizationPreview`. Endpoints and fixed, timed, or booked stops stay at their original indices. Other waypoints stay between the same anchors. For itinerary stops, previews require same-day stops supplied in itinerary order and every timed or booked stop between the first and last referenced stops. The preview uses a nearest-neighbor candidate and offers it only when its routed duration improves. It can be absent if the candidate is unavailable and does not check schedule feasibility. The primary route always follows request order. Apply an accepted itinerary reorder through the existing revision-checked itinerary API.

When routing is enabled, opening an itinerary can request travel estimates automatically. Compute each leg from the previous exit to the next entrance. Split requests at missing locations, changes of mode, transport journeys or day boundaries. Share the endpoint between consecutive batches of up to twelve points. Omit the path and estimate for any leg without a result.

## Durable trip data

- `POST /trips` accepts optional `destination`. An object uses the same pinned location as search results, with `name`, WGS84 `latitude` and `longitude`, optional `address` and optional `metadata`. Missing or null means no destination.
- `PATCH /trips/{tripId}` preserves the destination when the field is omitted. Send `"destination": null` to clear it or a complete pinned location object to replace it. The patch uses the normal trip revision check.
- Read `destination` on each entry in `GET /trips` and on `trip.destination` in snapshots returned by trip and map operations. This includes `GET /trips/{tripId}`, `GET /trips/{tripId}/snapshot` and each snapshot in `GET /snapshot`. The server omits the field when unset. Snapshot version remains 1.
- Use destination coordinates as the initial map center when there are no itinerary points to fit and as a search bias when there is no more specific stop context. Keep the map position during edits. Preserve source metadata and display returned attribution when showing the destination. The destination is independent of trip title, home time zone, itinerary stops and saved places.

- `GET/POST /trips/{tripId}/saved-places` lists or creates saved places. A saved place has a UUID, a `location` with coordinates, and optional `notes`.
- `GET/PUT/DELETE /trips/{tripId}/saved-places/{placeId}` reads, replaces, or deletes one. A replacement clears omitted optional fields.
- `POST /trips/{tripId}/saved-places/{placeId}/add-to-itinerary` takes `dayDate`, optional `position` and stop `category`, creates a stop with the saved name, location and a savedPlaceId link, and keeps the saved place. Pass `copyNotes: true` to copy the saved note once. Visit notes are independent by default.
- `GET/POST /trips/{tripId}/saved-routes` lists or calculates and saves a named route. Send `{name, expectedRevision, route: RouteRequest}` with preview disabled. The server persists the ordered geometry, resolved waypoint coordinates and original stop references at the time of saving. Recalculate with either a saved waypoint’s coordinates or its stop ID. The `savedRoutes` capability includes offline reads and deletion. Calculating or saving a new route requires `routing`.
- `GET/DELETE /trips/{tripId}/saved-routes/{routeId}` reads or deletes one.

Writes use `expectedRevision` (delete also accepts `If-Match`), increment the trip revision once, and return a snapshot and revision ETag. Reads and manual place writes work without a map or lookup provider. Snapshot version remains 1 with additive `savedPlaces`, `savedRoutes`, and optional `Location.metadata` fields. Location metadata includes category, suggested time zone, source name, source ID and attribution. A suggested time zone does not change any scheduled moment. Stop edits from older clients retain location metadata when they resend the same coordinates.

## Operator configuration

| Variable | Values |
| --- | --- |
| `ILLUC_MAP_STYLE_MODE` | `openfreemap` (default), `custom`, or `disabled`. This controls the basemap independently of lookup and routing. |
| `ILLUC_MAP_STYLE_URL` | Required for `custom`. Use a public HTTP(S) URL or a same-origin absolute path without credentials, query or fragment. The client must be able to fetch the style and its sources. |
| `ILLUC_MAP_STYLE_ATTRIBUTION` | Required plain display text in custom mode. Preserve the style's own source attribution as well. |
| `ILLUC_GEOAPIFY_API_KEY` | Server-only. When set, upgrades unset provider selectors (`ILLUC_MAP_GEOCODER`, `ILLUC_MAP_PLACES`, `ILLUC_MAP_ROUTER`) to Geoapify. |
| `ILLUC_MAP_GEOCODER`, `ILLUC_MAP_PLACES` | Independently select `osm`, `geoapify`, `local`, or `disabled`. Default is `geoapify` when a key is set, otherwise `osm` (keyless public Photon for geocoding/autocomplete/reverse and Overpass API for Explore POIs and place details). Geoapify selected without a key is unavailable. |
| `ILLUC_MAP_ROUTER` | Selects `geoapify`, `local`, or `disabled` (`osm` is not allowed). Default is `geoapify` when a key is set, otherwise `disabled`. |
| `ILLUC_MAP_LOCAL_GEOCODER_URL`, `ILLUC_MAP_LOCAL_PLACES_URL`, `ILLUC_MAP_LOCAL_ROUTER_URL` | Base HTTP(S) URLs required for corresponding `local` selections. The regional gateway implements the corresponding Geoapify-compatible `/v1/geocode/{search,autocomplete,reverse}`, `/v2/places` and `/v2/place-details`, or `/v1/routing` subset without an API key. A local gateway can translate a regional stack to this interface. |

Default styling uses OpenFreeMap Liberty and credits OpenFreeMap, OpenMapTiles, and OpenStreetMap contributors. Render returned attribution wherever saved or live data is displayed. Default keyless lookup uses public Photon ("Search by Photon", "© OpenStreetMap contributors") and Overpass ("© OpenStreetMap contributors"). For Geoapify output, display its data-source labels and link the “Powered by Geoapify” label to [Geoapify](https://www.geoapify.com/) as required by the [free plan](https://www.geoapify.com/pricing/). Local gateways must supply source attribution or set an appropriate source in each response. The backend keeps bounded in-memory LRU lookup caches (up to 256 entries) for `osm` and Geoapify responses, honoring upstream cache restrictions, and stores only user-selected locations and routes in PostgreSQL. There is no tile download or automatic offline route recalculation.

The client fetches basemap assets directly, exposing its IP and viewport to the tile host. The server sends search text or coordinates to the corresponding lookup provider when explicitly requested. It sends waypoint coordinates to the routing provider, without itinerary titles, identities, bookings or notes. Manual edits and snapshot reads make no provider calls. Provider requests have a four-second deadline (nine seconds for Overpass), with a second request possible for explicit previews. The backend accepts at most 30,000 route positions. Lookup responses can be held in memory when upstream response headers permit it (default fallback TTLs: 600 s for Photon, 1,800 s for Overpass, 60 s for Geoapify), and Overpass requests use a conservative token bucket plus viewport/radius clamping. Map write request bodies are limited to 64 KiB. Use `Retry-After` on 429, and treat 502/504 as transient and 503 as an unavailable capability. An unroutable waypoint sequence returns 422. Provider keys, private service URLs and upstream error bodies are never returned to clients.

Primary references include [OpenFreeMap setup](https://openfreemap.org/quick_start/), [Geoapify API documentation](https://apidocs.geoapify.com/), and [Geoapify data and privacy guidance](https://www.geoapify.com/maps-geocoding-routing-apis-gdpr-compliant-application/).
