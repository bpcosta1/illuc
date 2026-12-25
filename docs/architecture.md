# Illuc architecture proposal

Illuc is a self-hosted travel planner for web and Android. The first release should let someone plan a trip on a laptop and find the itinerary on their phone in airplane mode. [TREK](https://github.com/liketrek/TREK) is the reference for how itineraries, places, bookings and collaboration fit together.

## One installation, two clients

Run one application container and PostgreSQL with Docker Compose. The application serves the web build and a JSON REST API under `/api/v1` on the same origin. Android users enter their server URL at sign-in. A private instance must be reachable from the phone to refresh data before departure.

- **Server** - Use Kotlin and Ktor. Keep accounts, trip membership, itineraries and bookings in separate modules within one process. Enforce access and editing rules on the server for both clients. [Ktor can serve the web build](https://ktor.io/docs/server-serving-spa.html), so operators only need to expose one application endpoint. Measure JVM memory on a small home server before setting hardware recommendations.
- **Web** - Use [React, TypeScript and Vite](https://react.dev/learn/build-a-react-app-from-scratch) for a responsive single-page app. Optimize for editing an itinerary beside a map, with a list view that works on narrow screens. Private planning screens have little need for search indexing or server rendering.
- **Android** - Use Kotlin, Jetpack Compose and Room. Follow [Android's offline-first guidance](https://developer.android.com/topic/architecture/data-layer/offline-first) by reading saved trips from local storage. Keep each server and account's data separate and remove its saved trips on sign-out.
- **Storage** - Use PostgreSQL for accounts, trip memberships, stops and bookings. Trip edits often touch several records together, such as moving a stop between days and updating both orders. Apply those changes in one transaction. Ship versioned migrations and test restoring a backup on a fresh instance.

## Deployment and releases

[Docker Compose](https://docs.docker.com/compose/how-tos/production/) is the officially supported deployment method. Ship a single ready-to-use `docker-compose.yaml` with one Illuc application image (containing the API and built web client, running non-root) alongside a pinned PostgreSQL 17 image. Keep the database on a persistent `data` volume and persist auto-generated unique first-start credentials in a `secrets` volume so `docker compose up -d` works out of the box without placeholder secrets while honoring explicit `.env` password overrides. Revisit Kubernetes only if operators request it.

- On pull requests and pushes to main, GitHub Actions tests the server and clients, checks the API contract, tests release tag logic, validates `docker-compose.yaml`, builds the image, and smoke-tests the Compose installation (including browser checks, persistence, and env password overrides).
- On a versioned release, run the checks against the release commit and [publish the tested multi-platform image to GitHub Container Registry](https://docs.github.com/en/actions/tutorials/publish-packages/publish-docker-images) (GHCR). Publish the exact numeric tag (for example `:1.2.0` or `:0.1.0`) first, then promote semver-aware floating channels (`:<major>.<minor>`, `:<major>` including `:0`, and `:latest`) only on success so older maintenance releases never roll newer channels back, prereleases never float, and failed or unpublished release records without an uploaded `illuc-version.json` never block promotion. Attach `docker-compose.yaml`, a digest-pinned `illuc.env.example`, and (for stable releases, after image publication succeeds) `illuc-version.json` (`{"version":"1.2.0"}`).
- Each operator decides when to upgrade. Default `:latest` installs update with `docker compose pull && docker compose up -d` without editing files. The server can periodically read `illuc-version.json` (enabled by default via `ILLUC_UPDATE_CHECKS`, configurable repository via `ILLUC_UPDATE_REPOSITORY`, and channel-aware via `ILLUC_IMAGE`) to surface update availability, but publishing a release never triggers an automatic update on an installation. Publish backup instructions, migration notes, and compatible Android versions with each release.

## Interface direction

Use liquid glass sparingly on controls that float above content. On a trip map, try a translucent day selector and a small cluster of map buttons. Use a subtle edge highlight and enough tint to keep icons legible over busy streets. Keep the itinerary, booking references, forms and primary actions on solid surfaces.

Use the same visual cues on Android and web while preserving native interactions. Test controls over pale maps, dark satellite imagery and photos in both themes. Provide a solid fallback for reduced transparency or devices where blur makes map panning stutter.

## Backend decision

Illuc uses Kotlin with Ktor. Kotlin keeps Android and server development in one language, and Ktor lets us compose [JSON handling](https://ktor.io/docs/server-serialization.html) and routing in the same process that serves the web build. The team owns conventions for validation, database access and migrations. Keep the server authoritative even if both Kotlin projects share a few pure functions.

Two alternatives preserve the same API and Compose layout.

- **Go with net/http** can [embed the web build](https://pkg.go.dev/embed) in one executable. Choose it if a small runtime footprint on constrained hosts is the deciding factor. It introduces a third language. Compare idle memory, startup time and memory during a trip refresh on representative hardware before assuming a meaningful advantage for the whole installation.
- **TypeScript with Fastify** aligns the server with the web client and supports [schema-based request validation](https://fastify.dev/docs/latest/Reference/Validation-and-Serialization/). Choose it if most work spans the browser and server. Keep the Android contract independently usable and versioned.

## What the clients share

Keep an OpenAPI contract in the repository alongside the server, web and Android projects. Generate TypeScript and Kotlin clients and test the server against the contract. Keep persistence models private to each platform. A phone may update months before its server, so keep changes additive within v1 and expose supported API versions at a discovery endpoint.

The revisioned trip snapshot contains ordered stops, day titles and notes, saved places, collections, routes and shared bookings. Days with details survive the removal of their last stop. A visit can reference one saved place while keeping an independent location and note. A booking can link to several stops or none. Stop writes can include `bookingChanges` to create or link reservations in the same transaction. Deleting a stop removes links and preserves confirmations.

Ticket metadata and originals use separate authenticated requests. Holders identify the travelers named on a ticket. The uploader and selected recipients can open it while they are trip members. Replacing a ticket rotates its ID so Android can discard a superseded copy during sync. Keep originals and issuer links out of the trip snapshot and route requests.

A single `GET /api/v1/trips/{id}` lets Android save a coherent itinerary for a flight. Use targeted writes for actions like moving a stop. Require the current revision for edits. If two people edit the same trip, reject the stale write, keep the user's draft and offer to reload the latest version. A trip-wide revision may cause unnecessary conflicts on busy trips. Move to finer revisions if that becomes common.

For Android, save a complete snapshot atomically and show the last successful refresh time. Retain the previous copy after a failed refresh. Require connectivity for edits initially. Queued offline edits would need retry, deletion and conflict handling across devices.

## Travel-specific decisions

- Store itinerary days as local calendar dates. Give each timed departure and arrival its own local date, time and time zone. A Lisbon to Tokyo flight can arrive the next day, and changing the phone's time zone should leave the itinerary intact.
- Saved places, itinerary locations, and saved route geometry live in PostgreSQL with the revisioned trip snapshot. Saved routes keep the resolved waypoint coordinates and any original stop references. Manual edits and snapshot reads work without a provider. Android can display synced geometry offline and can use previously downloaded tiles for supported styles. New route calculations and tile downloads need reachable services.
- The authenticated map API publishes the style and capability flags. Clients fetch the style and its sources directly. The backend mediates geocoding, discovery, and routing through independent server-side selectors. With default zero-config settings, OpenFreeMap supplies the basemap, keyless public OpenStreetMap services (`osm`: Photon and Overpass) supply search and Explore POIs, and routing is disabled. Setting `ILLUC_GEOAPIFY_API_KEY` automatically upgrades unset search, POI, and routing selectors to Geoapify using a server-only key. A private local gateway can translate the same API subset to regional data. See [provider configuration and data flows](deployment.md#maps-and-place-providers) and the [API contract](../backend/maps-contract.md).
- Illuc uses local user accounts (`admin` and `user` instance roles) with invite-only registration and a one-time setup token for bootstrapping the first administrator. Trips start private to their creator and use per-trip roles (`owner`, `editor`, `viewer`) enforced server-side on every itinerary, booking, map, route, and snapshot endpoint. Instance administrators manage accounts, invitations, and updates without automatically gaining visibility into other users' private trips. Android isolates cached Room data by server, user, and session namespace, purges removed trips on the next successful sync, and wipes local cache on sign-out or session revocation. OIDC/SSO, passkeys/2FA, public read-only trip links, reusable groups, email delivery, and multi-tenant hosted billing are intentionally deferred.

## First release test

Start a fresh installation, create a trip in the browser, add an overnight flight and reorder two stops. Sign in from Android and save the trip. In airplane mode, restart the phone app and verify the stop order, addresses, booking references and local times. Edit the trip on the web, reconnect the phone and verify that a refresh brings it up to date. Once individual accounts exist, repeat with a second account that has no access to the trip and verify that it cannot read the saved data or fetch the trip.
