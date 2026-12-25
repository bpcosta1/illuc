# Self-Hosting Illuc

Illuc runs as a single application container alongside PostgreSQL using Docker Compose. The default `docker-compose.yaml` works out of the box with no manual editing or placeholder secrets.

## Quick Start

1. Create a dedicated directory (keep its name stable because Docker Compose derives volume names from it) and download `docker-compose.yaml`:

   ```sh
   mkdir -p illuc && cd illuc
   curl -fsSLO https://raw.githubusercontent.com/bpcosta1/illuc/main/docker-compose.yaml
   ```

   You can also download `docker-compose.yaml` from any GitHub release.

2. Start Illuc:

   ```sh
   docker compose up -d
   ```

   On first start, the one-shot `init` service generates a unique random database password and a one-time initial setup token inside the `secrets` Docker volume (`0600`, owned by the non-root app user `10001:10001`). Neither secret is printed to container logs.

3. Retrieve your one-time setup token:

   ```sh
   docker compose exec app cat /run/illuc-secrets/setup_token
   ```

4. Open `http://127.0.0.1:8080` in your browser, enter the setup token, and create the initial administrator account.

## Accounts, Invitations, and Permissions

Illuc uses individual user accounts with public registration disabled (`invite_only`).

- **Instance roles**: `admin` and `user`. Administrators can create accounts, generate single-use revocable invitation links, disable or re-enable accounts, reset other users' passwords, promote/demote roles, and view software update notices.
- **Trip privacy**: Every trip starts private to its owner. Administrators do not automatically see other users' private trips in the dashboard or API.
- **Trip roles**:
  - **Owner**: View, save offline, edit itinerary/maps, add/remove members, change collaborator roles, transfer ownership, and delete the trip.
  - **Editor**: View, save offline, edit itinerary/maps, and leave the trip.
  - **Viewer**: View itinerary/maps, save offline, calculate route previews, and leave the trip.
- **Inviting people**:
  - From any owned trip's **Share** modal, add existing active users by username or (as an administrator) generate a single-use time-limited invitation link (`/invite/<token>`) that creates their account and adds them directly to that trip.
  - From **Manage instance** in the account menu, administrators can also create standalone accounts or standalone invitation links so friends and family get their own private space.

### Upgrading from a Legacy Shared-Password Installation

If you are upgrading an existing installation that previously used `ILLUC_PASSWORD`:

1. Take a database backup before pulling the new image.
2. Run `docker compose pull && docker compose up -d`.
3. Flyway automatically clears legacy shared sessions while preserving all existing trips.
4. Retrieve the generated one-time setup token (`docker compose exec app cat /run/illuc-secrets/setup_token`) or supply `ILLUC_SETUP_TOKEN` in `.env`, then open the web app to create the initial administrator account.
5. All existing trips are atomically assigned to that initial administrator account. Any legacy `ILLUC_PASSWORD` value in `.env` is ignored and can be removed.

## Configuration Options

No `.env` file is required for a default installation. If you want to customize settings, create a `.env` file alongside `docker-compose.yaml` (`chmod 600 .env`) with any of the optional variables below.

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

## Maps

The default zero-config install uses a keyless OpenFreeMap Liberty basemap and keyless public OpenStreetMap lookup (`osm`: Photon for address search/autocomplete/reverse and Overpass API for nearby Explore POIs and place details). Routing is disabled until configured. Existing saved places and routes remain available even if all providers are disabled.

- **Zero-config (default).** Leave `ILLUC_GEOAPIFY_API_KEY` and `ILLUC_MAP_*` unset to use OpenFreeMap for the basemap and `osm` (Photon + Overpass) for search and Explore POIs, with routing disabled.
- **Hosted.** Set `ILLUC_GEOAPIFY_API_KEY` in the server's `.env` and run `docker compose up -d`. Unset selectors automatically upgrade search, Explore POIs, and routing to Geoapify. Configure `ILLUC_MAP_GEOCODER` and `ILLUC_MAP_PLACES` individually with `osm`, `geoapify`, `local`, or `disabled`, and `ILLUC_MAP_ROUTER` with `geoapify`, `local`, or `disabled`. Keep the key out of client-visible URLs, shared configuration output, and logs. Preserve data-source credits and the linked “Powered by Geoapify” attribution. [Geoapify attribution and plans](https://www.geoapify.com/pricing/)
- **Manual.** Set `ILLUC_MAP_GEOCODER=disabled`, `ILLUC_MAP_PLACES=disabled`, and `ILLUC_MAP_ROUTER=disabled`. Set `ILLUC_MAP_STYLE_MODE=disabled` if you also want to stop basemap requests. Coordinates can still be entered and saved.
- **Local.** Point the matching `ILLUC_MAP_LOCAL_GEOCODER_URL`, `ILLUC_MAP_LOCAL_PLACES_URL`, or `ILLUC_MAP_LOCAL_ROUTER_URL` at a private gateway and set each corresponding selector to `local`. For a regional basemap, set `ILLUC_MAP_STYLE_MODE=custom` plus `ILLUC_MAP_STYLE_URL` and `ILLUC_MAP_STYLE_ATTRIBUTION`. The assets must be reachable from clients. [Regional setup guide](https://github.com/bpcosta1/illuc/blob/main/docs/regional-maps.md)

Clients load basemap assets directly. The asset host receives the client's IP and can infer the viewed area from tile requests. The default style credits OpenFreeMap, OpenMapTiles, and OpenStreetMap contributors. The Illuc server forwards lookup text and coordinates, or route mode and waypoint coordinates, only to the configured provider for that request. When routing is configured, opening a day can automatically send its waypoint coordinates for travel estimates. Set `ILLUC_MAP_ROUTER=disabled` to opt out across the server. Trip titles, bookings, identities, and notes stay in Illuc. [OpenFreeMap setup](https://openfreemap.org/quick_start/) · [Geoapify privacy guidance](https://www.geoapify.com/maps-geocoding-routing-apis-gdpr-compliant-application/)

For a blank map, check the client can reach the style and its sources, including HTTPS and cross-origin access. For missing lookup or routing controls, check the selector and key or local URL. See the [map configuration and troubleshooting guide](https://github.com/bpcosta1/illuc/blob/main/docs/deployment.md#maps-and-place-providers).

## Image Tags and Pinning

Official multi-platform images (`linux/amd64` and `linux/arm64`) are published to GitHub Container Registry (`ghcr.io/bpcosta1/illuc`).

| Tag | Tracks | Example |
| --- | --- | --- |
| `:latest` | Most recent stable release | `ghcr.io/bpcosta1/illuc:latest` |
| `:<major>` | Most recent release within a major version (including `:0` for `0.x`) | `ghcr.io/bpcosta1/illuc:1`, `ghcr.io/bpcosta1/illuc:0` |
| `:<major>.<minor>` | Most recent patch within a minor version | `ghcr.io/bpcosta1/illuc:1.2`, `ghcr.io/bpcosta1/illuc:0.1` |
| `:<major>.<minor>.<patch>` | Specific release | `ghcr.io/bpcosta1/illuc:1.2.0`, `ghcr.io/bpcosta1/illuc:0.1.0` |
| `:<version>@sha256:...` | Immutable digest pin (provided in each release's `illuc.env.example`) | `ghcr.io/bpcosta1/illuc:1.2.0@sha256:...` |

### Pre-1.0 versions (`0.x.y`)

Every stable `0.x.y` release publishes the full set of stable aliases:

- `:0.1.0` (exact), `:0.1` (most recent patch within `0.1`), `:0` (most recent release within `0.x`), and `:latest` (when highest stable overall).
- Because SemVer allows breaking changes between `0.x` minor releases (`0.1` -> `0.2`), pin `:<major>.<minor>` (for example `:0.1`) or an exact release/digest if you want to stay on patch updates only before `1.0.0`.

### Channel safety guarantees

- **Prereleases never float**: tags such as `:1.2.0-rc.1` (or GitHub releases marked as prerelease) publish only their exact tag and never update `:latest`, `:<major>`, `:<major>.<minor>`, or `illuc-version.json`.
- **Maintenance releases never roll channels back**: publishing a backport (for example `v1.1.9` after `v1.2.0`, or `v0.1.3` after `v0.2.0`) updates its minor tag only; higher major tags and `:latest` remain on the newer release.
- **Failed or unpublished releases never block promotion**: only completed, published stable releases with an uploaded `illuc-version.json` asset count when evaluating channel promotion or update availability.
- **Atomic promotion**: floating tags move only after the multi-platform exact image push succeeds.

### Pinning a channel or version

To track a minor line or pin an exact release without editing `docker-compose.yaml`, set `ILLUC_IMAGE` in `.env`:

```sh
ILLUC_IMAGE=ghcr.io/bpcosta1/illuc:1.2
```

Or use the exact digest-pinned `illuc.env.example` attached to a GitHub release (rename it to `.env` and run `chmod 600 .env`).

## Updating Illuc

Illuc never installs updates automatically. When a newer stable release is available, take a backup first and update on your own schedule.

### Default installs (`:latest`, `:0`, `:0.1`, `:1`, or `:1.2`)

No file editing is required:

```sh
docker compose pull && docker compose up -d
```

Your database (`data` volume) and generated credentials (`secrets` volume) persist across upgrades. Flyway applies any schema migrations automatically on startup.

### Exact or digest-pinned installs

1. Check the release notes for migration and Android client compatibility notes.
2. Update `ILLUC_IMAGE` in `.env` to the target tag or digest from the new release's `illuc.env.example`.
3. Pull and recreate:

   ```sh
   docker compose pull && docker compose up -d
   ```

## Backups and Restore

Illuc stores application state in two named Docker volumes:

- `data` - PostgreSQL 17 cluster (`/var/lib/postgresql/data`) containing users, invitations, trips, trip memberships, stops, saved places and routes, collections, bookings, original ticket files, and sessions.
- `secrets` - Generated credentials (`/run/illuc-secrets/db_password` and `/run/illuc-secrets/setup_token`) when not overridden via `.env`.

Ticket uploads support PDF, JPEG and PNG files up to 8 MiB. Allow 12 MiB JSON requests at the reverse proxy to account for base64 encoding. Originals are part of the database backup. Restrict access to backups and avoid logging request bodies.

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

Store backup files off the host and test restoring them periodically.

### Restore or roll back

If a migration prevents downgrading in place, keep the failed stack stopped and restore into a **fresh directory** (distinct Compose project name) using the previous `ILLUC_IMAGE`:

```sh
# Optional: set ILLUC_IMAGE in .env inside the new directory
docker compose up -d --wait db
docker compose exec -T db pg_restore -U illuc -d illuc --exit-on-error < /path/to/illuc.dump
docker compose up -d --wait
```

## Reverse Proxy and Android

The default Compose file publishes Illuc only on `127.0.0.1:8080` and does not expose PostgreSQL outside the Compose network.

To reach Illuc from the Android app or another device:

1. Complete initial administrator setup in a web browser first.
2. Place a reverse proxy with a trusted HTTPS certificate (such as Caddy, nginx, or Traefik) in front of `http://127.0.0.1:8080`.
3. Add `TRUST_FORWARDED_HEADERS=true` to `.env` and run `docker compose up -d`.
4. Enter your HTTPS origin (for example `https://trips.example.com`), username, and password in the Android app. A phone's own `localhost` does not reach your server.
5. Keep your instance on a trusted network, Tailscale/WireGuard VPN, or behind proxy-level rate limiting; the login endpoint does not enforce built-in rate limiting.

## Account Management and Troubleshooting

### Resetting a user's password or revoking access

Open the account menu in the web app and choose **Manage instance**:

- **Reset password**: Sets a new password for the selected user and immediately revokes all of their active sessions.
- **Disable account**: Immediately revokes all active sessions for that user and prevents sign-in until re-enabled.
- **Self-service password change**: Any user can update their display name or password from **Account settings** (changing your own password revokes all other sessions while keeping your current session signed in).

### Using a custom initial setup token

Before completing first-run setup, add `ILLUC_SETUP_TOKEN` to `.env` (`chmod 600 .env`) and recreate `app`:

```sh
printf 'ILLUC_SETUP_TOKEN=%s\n' 'your-strong-setup-token' >> .env
chmod 600 .env
docker compose up -d
```

Existing database data and the persisted `db_password` remain untouched. Once the first administrator account is created, `ILLUC_SETUP_TOKEN` is no longer needed.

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
