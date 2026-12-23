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

   On first start, the one-shot `init` service generates unique random database and instance passwords and persists them inside the `secrets` Docker volume (`0600`, owned by the non-root app user `10001:10001`). Neither password is printed to container logs.

3. Retrieve your generated initial instance password:

   ```sh
   docker compose exec app cat /run/illuc-secrets/instance_password
   ```

4. Open `http://127.0.0.1:8080` in your browser and sign in with that password.

## Configuration Options

No `.env` file is required for a default installation. If you want to customize settings, create a `.env` file alongside `docker-compose.yaml` (`chmod 600 .env`) with any of the optional variables below.

| Variable | Default | Description |
| --- | --- | --- |
| `ILLUC_IMAGE` | `ghcr.io/bpcosta1/illuc:latest` | Container image reference and tag (or digest pin). Passed through to the app for channel-aware update instructions. |
| `ILLUC_PASSWORD` | Auto-generated in `secrets` volume | Shared household instance password. Setting this in `.env` overrides the generated password on next `docker compose up -d`. |
| `DB_PASSWORD` | Auto-generated in `secrets` volume | PostgreSQL password used when initializing a new `data` volume and connecting the app. |
| `ILLUC_BIND` | `127.0.0.1` | Host interface to bind. Keep `127.0.0.1` when terminating TLS at a local reverse proxy. |
| `ILLUC_PORT` | `8080` | Host port mapped to container port `8080`. |
| `ILLUC_UPDATE_CHECKS` | `true` | Enables periodic read-only checks against the public GitHub Releases API (requiring an uploaded `illuc-version.json` asset) to show when a newer stable release is available. Set to `false` to disable outbound update checks. Illuc never auto-updates. |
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

Clients load basemap assets directly. The asset host receives the client's IP and can infer the viewed area from tile requests. The default style credits OpenFreeMap, OpenMapTiles, and OpenStreetMap contributors. The Illuc server forwards lookup text and coordinates, or route mode and waypoint coordinates, only to the configured provider for that request. Trip titles, bookings, identities, and notes stay in Illuc. [OpenFreeMap setup](https://openfreemap.org/quick_start/) · [Geoapify privacy guidance](https://www.geoapify.com/maps-geocoding-routing-apis-gdpr-compliant-application/)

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

- `data` - PostgreSQL 17 cluster (`/var/lib/postgresql/data`) containing trips, stops, saved places and routes, bookings, and sessions.
- `secrets` - Generated credentials (`/run/illuc-secrets/db_password` and `/run/illuc-secrets/instance_password`) when not overridden via `.env`.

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
# Optional: set ILLUC_IMAGE and ILLUC_PASSWORD in .env inside the new directory
docker compose up -d --wait db
docker compose exec -T db pg_restore -U illuc -d illuc --exit-on-error < /path/to/illuc.dump
docker compose up -d --wait
```

## Reverse Proxy and Android

The default Compose file publishes Illuc only on `127.0.0.1:8080` and does not expose PostgreSQL outside the Compose network.

To reach Illuc from the Android app or another device:

1. Place a reverse proxy with a trusted HTTPS certificate (such as Caddy, nginx, or Traefik) in front of `http://127.0.0.1:8080`.
2. Add `TRUST_FORWARDED_HEADERS=true` to `.env` and run `docker compose up -d`.
3. Enter your HTTPS origin (for example `https://trips.example.com`) and instance password in the Android app. A phone's own `localhost` does not reach your server.
4. Keep your instance on a trusted network, Tailscale/WireGuard VPN, or behind proxy-level rate limiting; the login endpoint does not enforce built-in rate limiting.

## Credential Rotation and Troubleshooting

### Switch from the generated password to your own password

Add `ILLUC_PASSWORD` to `.env` (`chmod 600 .env`) and recreate `app`:

```sh
printf 'ILLUC_PASSWORD=%s\n' 'your-strong-password' >> .env
chmod 600 .env
docker compose up -d
```

Existing database data and the persisted `db_password` remain untouched.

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
