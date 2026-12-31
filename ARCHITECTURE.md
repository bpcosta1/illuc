# Illuc architecture

One installation serves two independently updated clients. The server owns authorization and trip state. Android keeps a local copy so a traveler can still open the itinerary when the server is unreachable.

## Runtime and code map

| Boundary | Entry point | Responsibility |
| --- | --- | --- |
| Application | [Ktor startup](backend/src/main/kotlin/app/illuc/backend/Application.kt) | Configure services, migrate PostgreSQL, register routes and serve the web bundle from one origin. |
| Database | [Database helpers](backend/src/main/kotlin/app/illuc/backend/db) and [Flyway migrations](backend/src/main/resources/db/migration) | Transactions, persistent records and schema evolution. |
| Browser | [React application](web/src/App.tsx) and [API client](web/src/api/client.ts) | Views and editing state, typed requests and recovery from stale edits. |
| Android | [Compose UI](android/app/src/main/java/app/illuc/android/ui) and [repository](android/app/src/main/java/app/illuc/android/data/repository/IllucRepository.kt) | Connect to the chosen server, refresh local data and expose it to screens. |
| Packaging | [Dockerfile](Dockerfile) and [Compose](docker-compose.yaml) | Package the built JVM distribution and web bundle. A one-shot init service prepares credentials before the database and application start. |

Kotlin keeps server and Android development in one language. The shared boundary is the [OpenAPI document](backend/openapi.yaml). Web generates [TypeScript definitions](web/src/api/generated.ts) from it. Android maintains its own [DTOs and HTTP client](android/app/src/main/java/app/illuc/android/data/api). Keep v1 changes additive where possible because an installed phone and a self-hosted server can be months apart. Discovery at `/api/v1/info` advertises supported API versions.

## Follow an edit

1. [Authentication](backend/src/main/kotlin/app/illuc/backend/auth) resolves the bearer session. [Trips](backend/src/main/kotlin/app/illuc/backend/trips) checks membership and role. Instance administration alone grants no access to another person's trips.
2. The client edits a revisioned snapshot. [Itinerary validation](backend/src/main/kotlin/app/illuc/backend/itinerary) interprets dates in the traveler's local calendar. Each departure and arrival can have its own time zone and date. Reordering changes positions. Moving a scheduled stop across days must preserve overnight offsets and account for daylight-saving changes.
3. For a revision-checked write the server locks the trip, checks the expected revision and commits related changes together. A stale write returns `409 stale_revision`. Restored trip and stop drafts keep their starting revision, unsaved fields and pending booking link edits so clients can detect newer writes, compare the latest server copy and reapply only changed fields without overwriting another traveler's edits. An omitted patch property keeps its value. Explicit null clears a nullable property.
4. A consistent snapshot gives both clients the same ordering and references. Android reads through [Room](android/app/src/main/java/app/illuc/android/data/local) and keeps the previous copy after a failed refresh. Scope cached data to the server, account and session. Purge inaccessible data on sync and clear private state on sign-out or session revocation.

## Data ownership

- Day titles and notes survive removal of the final stop. A saved place can belong to multiple collections. Each visit keeps its own location and note, even after the saved place is removed.
- Activities and meals are day visits. Stays, journeys and ordered transportation segments belong to the trip. Clients derive check-in, checkout, morning origin and travel rows from those records. A day can store an origin override independently of its visits.
- A booking belongs to the trip and has its own category. It can link to visits, stays and journeys. Deleting an event removes its links and preserves the confirmation. Visit and trip event writes can update booking links in the same transaction.
- Travel preferences are trip-scoped, revision-checked choices keyed by ordered endpoints. Calculated geometry is keyed separately by routing mode and waypoint coordinates. Each client derives morning origins and checks neighboring visits from local moments, saved durations and available travel estimates. Both clients use the same origin for Directions and scheduling. Checkout time does not constrain departure. Deleting a stay or segment removes its travel preferences. Flyway V9 introduces trip events, V10 adds durations and travel preferences, and V11 removes preferences when their event is deleted. Android uses Room 6 to 7 for trip events and 7 to 8 for duration and travel preferences.
- [Day planning](backend/src/main/kotlin/app/illuc/backend/planner) reads a consistent snapshot, releases the database connection and then requests any routing estimates. An editor can [preview changes](backend/maps-contract.md#day-planner) before applying one option under the trip revision lock. Visit progress is shared trip data. Flyway V14 and Room 9 to 10 give existing stops a planned status. A delayed departure overrides the scheduled end for travel calculations while preserving the original visit times.
- [Tickets](backend/src/main/kotlin/app/illuc/backend/tickets) have separate authenticated metadata and file requests. Keep originals and private issuer URLs out of shared snapshots. Passes can optionally bind to a journey, segment, stay or visit and validity window; new booking creation and stop linking run in the same transaction as the upload so failed uploads preserve existing links. Holders stay separate from recipients. Access requires membership and an uploader or recipient grant. Trip owners can permanently delete unavailable uploads from former members or demoted viewers without disclosing originals. Replacement rotates the ticket ID and sync refreshes private tickets so offline devices purge revoked copies on their next successful sync.
- [Maps](backend/src/main/kotlin/app/illuc/backend/maps) mediate lookup and routing. Clients fetch basemap assets directly. Manual edits and saved geometry remain usable through provider outages. See the [map contract](backend/maps-contract.md) for integrations and [operator guide](docs/deployment.md#maps-and-place-providers) for data flows.
- [Explore](backend/src/main/kotlin/app/illuc/backend/explore) ranks candidate places against a member's trip snapshot. Planned and saved state come from the trip. Personal dismissals stay separate from shared revisions and snapshots. See [recommendations](backend/maps-contract.md#trip-recommendations) for scope, ranking and curation.
- [Weather](backend/src/main/kotlin/app/illuc/backend/weather) mediates trip-scoped daily and hourly forecasts plus far-future seasonal climate averages separately from revisioned snapshots, clustering per-day coordinates and quantizing requests before calling the configured provider. Android caches trip weather in a non-cascade Room table (migration 8 to 9) and purges it on trip removal or sign-out. See the [operator guide](docs/deployment.md#maps-and-place-providers) for configuration and privacy notes.
- [Update checks](backend/src/main/kotlin/app/illuc/backend/updates) cache stable release information for administrators. [Publication](docs/ci-cd.md) and [installation upgrades](docs/deployment.md#updating-illuc) are independent.

## HTTP boundaries

The [HTTP layer](backend/src/main/kotlin/app/illuc/backend/http) separates readiness, JSON errors and static files. Unknown API routes must return JSON errors. Missing assets must return 404. Browser deep links fall back to the SPA entry point. Keep immutable caching on fingerprinted assets and revalidate the entry point.

See [Contributing](CONTRIBUTING.md) for checks that cross these boundaries and [Design](DESIGN.md) for the UI contract.
