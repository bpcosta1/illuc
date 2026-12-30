# Self-Hosting Illuc

Illuc runs as a single application container alongside PostgreSQL using Docker Compose. The default `docker-compose.yaml` works out of the box with no manual editing or placeholder secrets.

## Quick start

1. Create a dedicated directory (keep its name stable because Docker Compose derives volume names from it) and download `docker-compose.yaml`:

   ```sh
   mkdir -p illuc && cd illuc
   curl -fsSLO https://raw.githubusercontent.com/bpcosta1/illuc/main/docker-compose.yaml
   ```

   You can also download `docker-compose.yaml` from a [release](https://github.com/bpcosta1/illuc/releases).

2. Start Illuc:

   ```sh
   docker compose up -d --wait
   ```

   On first start, the one-shot `init` service generates a unique random database password and a one-time initial setup token inside the `secrets` Docker volume (`0600`, owned by the non-root app user `10001:10001`). Neither secret is printed to container logs.

3. Retrieve the one-time setup token. If you set `ILLUC_SETUP_TOKEN`, use that value and skip this command.

   ```sh
   docker compose exec app cat /run/illuc-secrets/setup_token
   ```

4. Open `http://127.0.0.1:8080` in your browser, enter the setup token, and create the initial administrator account. This closes initial setup.

## Accounts, invitations, and permissions

Illuc uses individual user accounts with public registration disabled (`invite_only`).

- **Instance roles**: `admin` and `user`. Administrators can create accounts, generate single-use revocable invitation links, disable or re-enable accounts, reset other users' passwords, promote/demote roles, and view software update notices.
- **Trip privacy**: Every trip starts private to its owner. Administrators do not automatically see other users' private trips in the dashboard or API.
- **Trip roles**:
  - **Owner**: View, save offline, edit itinerary/maps, add/remove members, change collaborator roles, transfer ownership, and delete the trip.
  - **Editor**: View, save offline, edit itinerary/maps, and leave the trip.
  - **Viewer**: View itinerary/maps, save offline, calculate route previews, and leave the trip.
- **Inviting people**:
  - From any owned trip's **Share & members** menu, generate a revocable trip-join link (`/join/<token>`) that defaults to **Viewer** and lets existing Illuc accounts join the trip. Trip-join links do not register new user accounts. Removing a member requires confirmation and offers simultaneous revocation of all active trip-join links so a removed user cannot rejoin through an old link.
  - From **Settings > Instance**, administrators can create new accounts or generate single-use time-limited registration invitation links (`/invite/<token>`) for people who do not yet have an Illuc account.

### Upgrading from a legacy shared-password installation

For installations that previously used `ILLUC_PASSWORD`, complete these steps.

1. Follow [Updating Illuc](#updating-illuc). Migration V4 clears shared sessions while preserving existing trips.
2. Follow the [first sign-in steps](#quick-start). Completing setup assigns all unowned legacy trips to the first administrator. Remove the ignored `ILLUC_PASSWORD` variable from `.env`.

## Plan visit times and travel

Activities and meals can have a local start time and either a duration or an explicit end. A visit can also be saved without a start or a pin. Visits with linked bookings are fixed when you shift flexible plans to new trip dates. Review the date warning before moving a fixed item. Its reservation times are edited separately in Bookings.

Use a travel row between visits, or between a stay origin and the first visit, to choose walking, cycling, driving, a manually timed public transport leg, or skip. The choice belongs to the ordered pair of endpoints and appears on both clients after refresh. A manual time or skip works when automatic routing is off or unavailable. Day totals identify how many legs are missing estimates. Schedule previews compare both neighbors and show minutes short when enough timing information is available.

## Configuration options

Defaults work without an environment file. For overrides, create a private `.env` next to `docker-compose.yaml` (`chmod 600 .env`). See the [example](../.env.example).

| Variable | Default | Description |
| --- | --- | --- |
| `ILLUC_IMAGE` | `ghcr.io/bpcosta1/illuc:latest` | Container image reference and tag (or digest pin). Passed through to the app for channel-aware update instructions. |
| `ILLUC_SETUP_TOKEN` | Auto-generated in `secrets` volume | Optional override for the one-time initial setup token used to create the first administrator account on an uninitialized database. Unused after setup completes. |
| `DB_PASSWORD` | Auto-generated in `secrets` volume | PostgreSQL password used when initializing a new `data` volume and connecting the app. |
| `ILLUC_BIND` | `127.0.0.1` | Host interface to bind. Keep `127.0.0.1` when terminating TLS at a local reverse proxy. |
| `ILLUC_PORT` | `8080` | Host port mapped to container port `8080`. |
| `ILLUC_UPDATE_CHECKS` | `true` | Enables periodic read-only checks against the public GitHub Releases API (requiring an uploaded `illuc-version.json` asset) to show administrators when a newer stable release is available. Set to `false` to disable outbound update checks. Illuc never auto-updates. |
| `ILLUC_UPDATE_REPOSITORY` | Baked into image (`bpcosta1/illuc`) | Optional `owner/repo` override for update checks (useful for forks or custom mirrors). |
| `TRUST_FORWARDED_HEADERS` | `false` | Set to `true` when running behind a trusted reverse proxy. |
| `SESSION_TTL_DAYS` | `30` | Active session lifetime in days (`1` to `3650`). |
| `DB_MAX_POOL_SIZE` | `10` | Maximum PostgreSQL connection pool size (`1` to `100`). |

## Maps and place providers

Manual coordinates, saved places and cached route geometry work even when providers are disabled. Put overrides in the [Compose environment](#configuration-options) and run `docker compose up -d` to apply them.

| Setting | Default and options |
| --- | --- |
| `ILLUC_MAP_STYLE_MODE` | `openfreemap` by default, or `custom` or `disabled`. |
| `ILLUC_MAP_STYLE_URL` | Required for `custom`. Use a client-reachable HTTP(S) URL or a same-origin path such as `/maps/style.json`. Omit credentials, query strings, and fragments. |
| `ILLUC_MAP_STYLE_ATTRIBUTION` | Required for `custom`. Supply 1-300 characters of plain credit text and keep any layer credits in the style. |
| `ILLUC_GEOAPIFY_API_KEY` | Unset by default. Enables Geoapify for providers without an explicit selection. Keep the key in the server's environment and restrict access to Docker inspection and rendered Compose output. |
| `ILLUC_MAP_GEOCODER`, `ILLUC_MAP_PLACES` | Each accepts `osm`, `geoapify`, `local`, or `disabled`. When unset, defaults to `osm` (keyless Photon / Overpass) without a Geoapify key, or `geoapify` when `ILLUC_GEOAPIFY_API_KEY` is set. Explicit empty values are invalid. |
| `ILLUC_MAP_ENRICHMENT` | Accepts `wikimedia` or `disabled`. When unset, defaults to `wikimedia` when `ILLUC_MAP_PLACES` resolves to `osm` or `geoapify`, and `disabled` for `local` or `disabled` places. Adds Wikipedia summaries and verified Wikimedia Commons photos on place detail lookups. Explicit empty values are invalid. |
| `ILLUC_MAP_TRANSIT` | Accepts `transitous`, `local`, or `disabled`. When unset, defaults to `transitous` when `ILLUC_MAP_PLACES` resolves to `osm` or `geoapify`, and `disabled` for `local` or `disabled` places. Powers on-demand public transport leg previews via Transitous (MOTIS) or a self-hosted MOTIS instance (`ILLUC_MAP_LOCAL_TRANSIT_URL`). Explicit empty values are invalid. |
| `ILLUC_MAP_ROUTER` | Accepts `geoapify`, `local`, or `disabled` (`osm` is not supported for routing). When unset, defaults to `disabled` without a Geoapify key, or `geoapify` when `ILLUC_GEOAPIFY_API_KEY` is set. Explicit empty values are invalid. |
| `ILLUC_MAP_LOCAL_GEOCODER_URL`, `ILLUC_MAP_LOCAL_PLACES_URL`, `ILLUC_MAP_LOCAL_ROUTER_URL` | Set the matching server-reachable HTTP(S) gateway base URL for each selector set to `local`. Omit credentials, query strings, and fragments. |
| `ILLUC_WEATHER_PROVIDER` | Accepts `open-meteo`, `local`, or `disabled`. When unset, defaults to `open-meteo` when `ILLUC_MAP_PLACES` resolves to `osm` or `geoapify`, and `disabled` for `local` or `disabled` places. Powers server-mediated 16-day forecasts (`api.open-meteo.com`) and 5-year seasonal climate averages (`archive-api.open-meteo.com`) on far-future trips. Explicit empty values are invalid. |
| `ILLUC_WEATHER_LOCAL_URL` | Required when `ILLUC_WEATHER_PROVIDER=local`. Set a server-reachable HTTP(S) gateway base URL implementing Open-Meteo `/v1/forecast` (and optional `/v1/archive`) without credentials, query strings, or fragments. |

- **Default.** OpenFreeMap supplies the basemap, Photon handles search, autocomplete and reverse geocoding, Overpass supplies Explore POIs and place details, Wikimedia supplies landmark summaries and verified photos on place detail lookups, and Open-Meteo supplies keyless weather forecasts and seasonal climate averages. Open-Meteo's free public API is licensed under CC BY 4.0 for non-commercial use; keep Open-Meteo attribution visible or point `ILLUC_WEATHER_PROVIDER=local` at a licensed proxy (or set `disabled`) for commercial deployments.
- **Hosted.** To use Geoapify only for routing, set the key and explicitly select `osm` for geocoding and places. Keep data-source credits and the linked “Powered by Geoapify” attribution. [Geoapify plans and attribution](https://www.geoapify.com/pricing/)
- **Manual.** Set `ILLUC_MAP_STYLE_MODE=disabled`, `ILLUC_MAP_GEOCODER=disabled`, `ILLUC_MAP_PLACES=disabled`, and `ILLUC_MAP_ROUTER=disabled` to avoid all map-provider requests (place enrichment, transit previews, and weather also default to `disabled` when places are disabled; set `ILLUC_WEATHER_PROVIDER=disabled` explicitly if you only want to turn off weather). Clear the Geoapify key if you no longer use it. Enter coordinates directly. To keep the visual basemap while disabling search and routes, leave the style mode at `openfreemap`.
- **Regional.** Follow the [local Photon, PostGIS, Valhalla, and vector basemap setup](regional-maps.md), or supply another service that implements the [local gateway contract](../backend/maps-contract.md#local-gateway).

Clients fetch style JSON, tiles, fonts, and sprites directly. The asset host can see the client's IP and infer the map area requested. OpenFreeMap's style credits OpenFreeMap, OpenMapTiles, and OpenStreetMap contributors. A custom style can make third-party requests through its sources, even when the style JSON itself is hosted locally. [OpenFreeMap setup and attribution](https://openfreemap.org/quick_start/)

For downloads and custom style permissions see [Android offline basemaps](../android/MAPS.md#offline-basemaps).

The Illuc server sends search text and its optional location bias, reverse coordinates, or the area and query of a places search to the corresponding provider. With routing enabled, opening the itinerary, previewing a visit or move, or comparing map days can automatically send the mode and waypoint coordinates to the router. Set `ILLUC_MAP_ROUTER=disabled` to prevent this installation-wide. For weather, the server clusters upcoming trip day coordinates within 20 km (up to 8 clusters per trip) and quantizes coordinates to 0.05 degrees (~5 km) before querying Open-Meteo or your local weather gateway; undated or past trips make no outbound weather requests. Trip titles, bookings, identities, stop names, and notes stay in Illuc. Manually saving a pin or reading a snapshot makes no lookup, routing, or weather request. The server stores saved places and legacy route records in PostgreSQL. Current clients can reuse matching route legs from those records. [Geoapify privacy guidance](https://www.geoapify.com/maps-geocoding-routing-apis-gdpr-compliant-application/)

Opening **Explore** or **Explore gap** in Plan can send the selected area to the configured places and landmark services. Previewing a gap suggestion can send its coordinates and the two surrounding locations to the configured router. Personal dismissals stay in the Illuc database. The bundled local food guide makes no network requests. No additional key is required. With place discovery and enrichment disabled, travelers can still plan from saved places.

If the basemap is blank, check the client can reach the style and every referenced asset over HTTPS on an HTTPS installation. Check CORS on each cross-origin asset host. For missing search or route controls, inspect `GET /api/v1/maps/config` with an authenticated session and check the matching selector and key or local URL. An enabled capability reports configuration and can still fail if its upstream is down. Wait for the retry interval after a 429, and check provider connectivity for 502/504. For a regional 422, check that the waypoints fall within a connected part of the routing graph. A map outage does not prevent manual edits.

## Image tags and pinning

Official multi-platform images (`linux/amd64` and `linux/arm64`) are published to GitHub Container Registry (`ghcr.io/bpcosta1/illuc`).

| Tag | Tracks | Example |
| --- | --- | --- |
| `:latest` | Most recent stable release | `ghcr.io/bpcosta1/illuc:latest` |
| `:edge` | Latest verified development build on `main` | `ghcr.io/bpcosta1/illuc:edge` |
| `:sha-<12 hex digits>` | Specific verified development commit | `ghcr.io/bpcosta1/illuc:sha-0123456789ab` |
| `:<major>` | Most recent release within a major version (including `:0` for `0.x`) | `ghcr.io/bpcosta1/illuc:1`, `ghcr.io/bpcosta1/illuc:0` |
| `:<major>.<minor>` | Most recent patch within a minor version | `ghcr.io/bpcosta1/illuc:1.2`, `ghcr.io/bpcosta1/illuc:0.1` |
| `:<major>.<minor>.<patch>` | Specific release | `ghcr.io/bpcosta1/illuc:1.2.0`, `ghcr.io/bpcosta1/illuc:0.1.0` |
| `:<version>@sha256:...` | Immutable digest pin (provided in each release's `illuc.env.example`) | `ghcr.io/bpcosta1/illuc:1.2.0@sha256:...` |

Before 1.0, minor versions can contain breaking changes. To stay on patch updates, pin a minor line such as `:0.2`. A backport can advance an older minor line without moving newer channels backwards. Prereleases publish only an exact tag.

### Pinning a channel or version

To track a minor line or pin an exact release without editing `docker-compose.yaml`, set `ILLUC_IMAGE` in `.env`:

```sh
ILLUC_IMAGE=ghcr.io/bpcosta1/illuc:1.2
```

Or use the exact digest-pinned `illuc.env.example` attached to a GitHub release (rename it to `.env` and run `chmod 600 .env`).

## Updating Illuc

Read the release notes for migration and client compatibility requirements. Stop writes and [back up the database](#backups-and-restore) first. Floating tags follow their channel. To change channels or update a pinned installation, set `ILLUC_IMAGE` in `.env` to the new tag or digest first.

```sh
docker compose pull && docker compose up -d
```

The `data` and `secrets` volumes persist across upgrades. Flyway applies schema migrations on startup.

## Trip planning upgrades

Flyway V9 moves lodging and reserved journeys into dedicated stays and transportation records and maps the old Other stop category to Activity. It retains linked confirmations, ticket IDs and access grants. Existing journeys stay visible in the itinerary. Incomplete stays remain available for review with their recorded dates and times. New clients read these records in snapshot version 2. Update Android to see migrated stays and journeys, then refresh while connected before using the trip offline.

## Ticket storage and upgrades

Existing confirmation IDs are retained when migrating stop references to trip bookings. Use a matching server and client for new planning features. Restoring an older release requires its pre-upgrade backup.

PDF, JPEG and PNG originals live inside PostgreSQL. Allow 12 MiB JSON requests at the reverse proxy for uploads up to 8 MiB after decoding. Keep request bodies out of logs. Protect database backups like the tickets they contain. There is no separate uploads volume.

A viewer can open a ticket shared with them. Membership and holder labels alone do not grant file access; access requires an explicit recipient grant (or being the uploader). Passes can optionally target a specific segment or visit and validity window. Booking fields and ordinary trip notes remain visible to the entire trip. Put a private issuer URL on the ticket itself. Trip owners can permanently delete unavailable uploads from former members or demoted viewers without disclosing the originals while keeping the booking and its itinerary links. Offline devices purge revoked private copies on their next successful sync, though files already saved offline remain readable until the device next connects.

## Backups and restore

Illuc stores application state in two named Docker volumes:

- `data` - PostgreSQL 17 cluster (`/var/lib/postgresql/data`) containing users, invitations, trips, trip memberships, stops, saved places and routes, collections, bookings, original ticket files, and sessions.
- `secrets` - Generated credentials (`/run/illuc-secrets/db_password` and `/run/illuc-secrets/setup_token`) when not overridden via `.env`.

### Create a verified database backup

Stop writes briefly, create a custom-format PostgreSQL dump, and verify its archive table of contents:

```sh
set -e
umask 077
docker compose stop app
backup="illuc-$(date -u +%Y%m%dT%H%M%SZ).dump"
docker compose exec -T db pg_dump -U illuc -Fc illuc > "$backup"
docker compose exec -T db pg_restore --list < "$backup" > /dev/null
docker compose start app
```

Store backup files off the host. Listing the archive checks its contents index only. Test a restore periodically and open a saved ticket to verify its contents.

### Restore or roll back

If a migration prevents downgrading in place, keep the failed stack stopped and restore the pre-upgrade dump into a **fresh directory** with a distinct Compose project name. Copy the previous release’s Compose file there and select its image before starting the database.

```sh
# Set ILLUC_IMAGE in .env inside the new directory before starting
docker compose up -d --wait db
docker compose exec -T db pg_restore -U illuc -d illuc --exit-on-error < /path/to/illuc.dump
docker compose up -d --wait
```

## Reverse proxy and Android

The default Compose file publishes Illuc only on `127.0.0.1:8080` and does not expose PostgreSQL outside the Compose network.

To reach Illuc from the Android app or another device:

1. Complete initial administrator setup in a web browser first.
2. Place a reverse proxy with a trusted HTTPS certificate (such as Caddy, nginx, or Traefik) in front of `http://127.0.0.1:8080`.
3. Add `TRUST_FORWARDED_HEADERS=true` to `.env` and run `docker compose up -d`.
4. Enter your HTTPS origin (for example `https://trips.example.com`), username, and password in the Android app. A phone's own `localhost` does not reach your server.
5. Keep your instance on a trusted network or VPN, or apply rate limits at the proxy.

## Account management and troubleshooting

### Resetting a user's password or revoking access

Open **Settings > Instance** in the web app.

- **Reset password**: Sets a new password for the selected user and immediately revokes all of their active sessions.
- **Disable account**: Immediately revokes all active sessions for that user and prevents sign-in until re-enabled.
- **Self-service password change**: Any user can update their display name or password from **Settings > Account** (changing your own password revokes all other sessions while keeping your current session signed in).

### Using a custom initial setup token

Set `ILLUC_SETUP_TOKEN` in a private `.env` before first setup and run `docker compose up -d`. This preserves existing data and the generated database password. Remove the override after creating the administrator.

### View logs and health

```sh
docker compose ps
docker compose logs --tail 100 app
docker compose logs init
```

To stop Illuc without deleting data:

```sh
docker compose down
```

Running `docker compose down -v` permanently deletes both the `data` and `secrets` volumes.

### PostgreSQL major version compatibility

`docker-compose.yaml` pins PostgreSQL 17 (`postgres:17-alpine@sha256:...`) mounted at `/var/lib/postgresql/data` so existing clusters remain compatible across Illuc upgrades. Do not bump the PostgreSQL major version in place without taking a `pg_dump` backup and restoring into a fresh volume.
