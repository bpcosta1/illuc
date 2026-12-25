# Self-hosting and releasing Illuc

For day-to-day operator documentation (options, custom version pins, backups, reverse proxy setup, and troubleshooting), see the [Self-Hosting Wiki](https://github.com/bpcosta1/illuc/wiki/Self-Hosting) (checked-in source in [`wiki/Self-Hosting.md`](../wiki/Self-Hosting.md)).

> Note: Until a remote repository is configured, `bpcosta1/illuc` is the provisional GitHub/GHCR repository slug derived from the active GitHub account (`bpcosta1`) and project name (`illuc`). Release CI automatically bakes `github.repository` into built images and rewrites release assets to match the publishing repository.

## Quick install

1. Download [`docker-compose.yaml`](../docker-compose.yaml) from `main` or a GitHub release into a dedicated directory. Keep the directory name stable because Compose derives project and volume names from it.
2. Run `docker compose up -d`.
   - On first start, the non-root one-shot `init` service (`10001:10001`) generates a unique random `db_password` and a one-time `setup_token` inside the persisted `secrets` Docker volume (`0600`) without writing secrets to container logs.
   - `db` (pinned `postgres:17-alpine`) reads `POSTGRES_PASSWORD_FILE` from `secrets` mounted read-only and stores database files in the `data` volume (`/var/lib/postgresql/data`).
   - `app` runs as non-root `10001:10001`, mounts `secrets` read-only, and listens at [http://127.0.0.1:8080](http://127.0.0.1:8080).
3. Obtain the generated one-time initial setup token:

   ```sh
   docker compose exec app cat /run/illuc-secrets/setup_token
   ```

4. Open [http://127.0.0.1:8080](http://127.0.0.1:8080), enter the setup token, and create the first administrator account. Once completed, the setup endpoint is permanently closed.
5. Optional overrides: create a `.env` file (`chmod 600 .env`, based on [`.env.example`](../.env.example)) to set `ILLUC_SETUP_TOKEN`, `DB_PASSWORD`, `ILLUC_IMAGE`, `ILLUC_BIND`, `ILLUC_PORT`, `ILLUC_UPDATE_CHECKS`, `ILLUC_UPDATE_REPOSITORY`, or `TRUST_FORWARDED_HEADERS`. Setting `ILLUC_SETUP_TOKEN` in `.env` overrides the generated setup token file on uninitialized instances while preserving the persisted database password.
6. For Android clients, complete initial administrator setup in a web browser first, place a reverse proxy with a trusted HTTPS certificate in front of `127.0.0.1:8080`, set `TRUST_FORWARDED_HEADERS=true`, and keep the instance on a trusted network or VPN.

## Accounts, roles, and upgrading from shared password

- **Instance roles**: `admin` and `user`. Administrators can provision accounts, generate single-use revocable registration invitation links (standalone or pre-linked to an owned trip), disable or re-enable accounts, reset other users' passwords, and see update notices. Public self-registration is disabled (`invite_only`).
- **Trip privacy**: Every trip starts private to its creator. Administrators do not automatically see other users' private trips through the app or API.
- **Trip roles**: `owner` (edit, share, transfer ownership, delete), `editor` (view, save offline, edit itinerary/maps, leave), and `viewer` (view, save offline, calculate route previews, leave).
- **Per-user sessions**: Each user manages and revokes only their own device sessions. Disabling an account or resetting its password immediately revokes all of that user's sessions.
- **Upgrading from a legacy `ILLUC_PASSWORD` deployment**: Flyway migration `V4` clears legacy shared sessions and preserves existing trips without an owner until the operator completes one-time setup using `/run/illuc-secrets/setup_token` (or `ILLUC_SETUP_TOKEN`). Completing setup atomically assigns all legacy trips to the new initial administrator account. Any legacy `ILLUC_PASSWORD` variable is ignored so previous household members cannot claim administrator access.

## Ticket storage and upgrades

Back up PostgreSQL before upgrading. Existing confirmation IDs are retained when migrating stop references to trip bookings. Use a matching server and client for new planning features. Restoring an older release requires its pre-upgrade backup.

PDF, JPEG and PNG originals live inside PostgreSQL. Allow 12 MiB JSON requests at the reverse proxy for uploads up to 8 MiB after decoding. Keep request bodies out of logs. Protect database backups like the tickets they contain. Check that a restore includes a readable file. There is no separate uploads volume.

A viewer can open a ticket shared with them. Membership alone does not grant file access. Booking fields and ordinary trip notes remain visible to the entire trip. Put a private issuer URL on the ticket itself. Removing access cannot recall files already downloaded to an offline device.

## Maps and place providers

The default zero-config install provides OpenFreeMap Liberty, keyless public OpenStreetMap lookup (`osm`: Photon for search/autocomplete/reverse and Overpass API for nearby Explore POIs and place details), and manual coordinate entry, saved places, and itinerary stops. Routing is disabled by default until you configure a routing provider. Setting `ILLUC_GEOAPIFY_API_KEY` automatically upgrades unset search, Explore POI, and routing selectors to Geoapify. Existing saved places and routes remain readable if you disable providers.

Put overrides in `.env` with file mode `600`, then run `docker compose up -d` to apply them.

| Setting | Default and options |
| --- | --- |
| `ILLUC_MAP_STYLE_MODE` | `openfreemap` by default, or `custom` or `disabled`. |
| `ILLUC_MAP_STYLE_URL` | Required for `custom`. Use a client-reachable HTTP(S) URL or a same-origin path such as `/maps/style.json`. Omit credentials, query strings, and fragments. |
| `ILLUC_MAP_STYLE_ATTRIBUTION` | Required for `custom`. Supply 1-300 characters of plain credit text and keep any layer credits in the style. |
| `ILLUC_GEOAPIFY_API_KEY` | Unset by default. When set, unset provider selectors automatically upgrade to Geoapify (search, Explore POIs, and routing). Keep the key in the server's environment and restrict access to Docker inspection and rendered Compose output. |
| `ILLUC_MAP_GEOCODER`, `ILLUC_MAP_PLACES` | Each accepts `osm`, `geoapify`, `local`, or `disabled`. When unset, defaults to `osm` (keyless Photon / Overpass) without a Geoapify key, or `geoapify` when `ILLUC_GEOAPIFY_API_KEY` is set. Explicit empty values are invalid. |
| `ILLUC_MAP_ROUTER` | Accepts `geoapify`, `local`, or `disabled` (`osm` is not supported for routing). When unset, defaults to `disabled` without a Geoapify key, or `geoapify` when `ILLUC_GEOAPIFY_API_KEY` is set. Explicit empty values are invalid. |
| `ILLUC_MAP_LOCAL_GEOCODER_URL`, `ILLUC_MAP_LOCAL_PLACES_URL`, `ILLUC_MAP_LOCAL_ROUTER_URL` | Set the matching server-reachable HTTP(S) gateway base URL for each selector set to `local`. Omit credentials, query strings, and fragments. |

- **Zero-config (default).** Leave `ILLUC_GEOAPIFY_API_KEY` and all `ILLUC_MAP_*` selectors unset. Illuc uses OpenFreeMap for the basemap, Photon (`osm`) for search/autocomplete/reverse geocoding, and Overpass (`osm`) for Explore POIs and place details, with routing disabled.
- **Hosted.** Set `ILLUC_GEOAPIFY_API_KEY` in the server's `.env` and leave any selectors you want to use with Geoapify unset. Set individual selectors to `osm` or `disabled` as needed. Keep data-source credits and the linked “Powered by Geoapify” attribution. [Geoapify plans and attribution](https://www.geoapify.com/pricing/)
- **Manual.** Set `ILLUC_MAP_STYLE_MODE=disabled`, `ILLUC_MAP_GEOCODER=disabled`, `ILLUC_MAP_PLACES=disabled`, and `ILLUC_MAP_ROUTER=disabled` to avoid all map-provider requests. Clear the Geoapify key if you no longer use it. Enter coordinates directly. To keep the visual basemap while disabling search and routes, leave the style mode at `openfreemap`.
- **Regional.** Follow the [local Photon, PostGIS, Valhalla, and vector basemap setup](regional-maps.md), or supply another service that implements the [local gateway contract](../backend/maps-contract.md#operator-configuration).

Clients fetch style JSON, tiles, fonts, and sprites directly. The asset host can see the client's IP and infer the map area requested. OpenFreeMap's style credits OpenFreeMap, OpenMapTiles, and OpenStreetMap contributors. A custom style can make third-party requests through its sources, even when the style JSON itself is hosted locally. [OpenFreeMap setup and attribution](https://openfreemap.org/quick_start/)

Android can download a compact area around trip pins with the default style. A custom HTTPS style requires an Android build with `-Pilluc.offlineStyleUrl=https://trips.example.com/maps/style.json` set to the exact resolved style URL. Keep all of that style's offline resources on the same origin. An offline tile pack does not provide search or route calculation.

The Illuc server sends search text and its optional location bias, reverse coordinates, or the area and query of a places search to the corresponding provider. With routing enabled, opening a day can automatically send the mode and waypoint coordinates to the router. Set `ILLUC_MAP_ROUTER=disabled` to prevent this installation-wide. Trip titles, bookings, identities, and notes stay in Illuc. Manually saving a pin or reading a snapshot makes no lookup or routing request. The server stores selected places and saved routes in PostgreSQL. [Geoapify privacy guidance](https://www.geoapify.com/maps-geocoding-routing-apis-gdpr-compliant-application/)

If the basemap is blank, check the client can reach the style and every referenced asset over HTTPS on an HTTPS installation. Check CORS on each cross-origin asset host. For missing search or route controls, inspect `GET /api/v1/maps/config` with an authenticated session and check the matching selector and key or local URL. An enabled capability reports configuration and can still fail if its upstream is down. Wait for the retry interval after a 429, and check provider connectivity for 502/504. For a regional 422, check that the waypoints fall within a connected part of the routing graph. A map outage does not prevent manual edits.

## Upgrade on your schedule

Illuc queries the public GitHub Releases API (requiring an uploaded `illuc-version.json` asset) when `ILLUC_UPDATE_CHECKS=true` (default) to inform operators when a newer stable version exists, but it never installs updates automatically.

Before upgrading, stop writes and create a verified PostgreSQL backup:

```sh
set -e
umask 077
docker compose stop app
backup="illuc-$(date -u +%Y%m%dT%H%M%SZ).dump"
docker compose exec -T db pg_dump -U illuc -Fc illuc > "$backup"
docker compose exec -T db pg_restore --list < "$backup" > /dev/null
docker compose start app
```

- **Floating installs**: run `docker compose pull && docker compose up -d` to update within your tag's version line. To move from `:0.1` to `0.2`, change `ILLUC_IMAGE` first. The default `:latest` follows the newest stable release.
- **Exact or digest-pinned installs**: update `ILLUC_IMAGE` in `.env` (using the new release's `illuc.env.example` if digest-pinning), then run `docker compose pull && docker compose up -d`.

If a migration prevents downgrading in place, restore into a **fresh directory with a distinct Compose project name** using the older image:

```sh
docker compose up -d --wait db
docker compose exec -T db pg_restore -U illuc -d illuc --exit-on-error < /path/to/illuc.dump
docker compose up -d --wait
```

## Publish a release

The workflow in [`.github/workflows/ci.yml`](../.github/workflows/ci.yml) verifies pull requests and pushes to `main` (backend tests, web checks, release tag logic tests, Compose validation, Docker build, zero-config + override + browser smoke tests, and Android checks).

Publishing a GitHub release tagged `vX.Y.Z` (or `vX.Y.Z-prerelease`) re-runs all checks and then executes the serialized `publish` job:

1. **Tag resolution** ([`scripts/release-tags.py`](../scripts/release-tags.py)):
   - Validates strict SemVer (`vX.Y.Z` or `vX.Y.Z-prerelease`, no leading zeros) and strips the leading `v` for container tags and `ILLUC_VERSION`.
   - Always builds and pushes the exact numeric multi-platform image (`linux/amd64`, `linux/arm64`), for example `:1.2.0` (or `:0.1.0`, `:1.2.0-rc.1`), with `VERSION` and `REPOSITORY=$GITHUB_REPOSITORY` baked via Dockerfile `ARG`.
   - Only after the exact multi-platform image push and manifest inspection succeed, promotes allowed floating tags via `docker buildx imagetools create`:
     - `:<major>.<minor>` if no higher published stable patch exists in that minor line.
     - `:<major>` (including `:0` for `0.x` releases) if no higher published stable release exists in that major line.
     - `:latest` if no higher published stable release exists overall.
   - Only completed, published stable releases (not draft, not prerelease, with `published_at` set and an uploaded `illuc-version.json` asset) count when deciding whether a higher release exists, so failed or unpublished release records never block promotion.
   - Prereleases (tag suffix or GitHub prerelease checkbox) never move floating tags.
   - Maintenance releases for older lines never roll back newer channels. When publishing a maintenance backport on GitHub, leave "Set as the latest release" unchecked.
2. **Release assets** (uploaded only after image publication succeeds):
   - `docker-compose.yaml` (defaulting to `:latest` on the publishing repository's GHCR package).
   - `illuc.env.example` (pinned to the exact tag and multi-platform digest `:<version>@sha256:...`).
   - `illuc-android.apk` (signed Android APK). See the [Android installation and signing instructions](../android/README.md).
   - `illuc-version.json` (stable releases only; omitted for prereleases) containing `{"version":"<numeric>"}` for the backend's periodic stable update check.

Ensure GitHub Actions has permission to write packages and release assets, and mark the GHCR package public after the first publish so anonymous pulls work. Include supported Android versions, backup instructions, and migration notes in each release description.

## Publish the wiki

Wiki pages live in [`wiki/`](../wiki/) so changes are reviewed alongside code and Compose updates. Once the GitHub repository and its Wiki tab are initialized (create the initial wiki page once in GitHub's UI if needed), publish using either:

- Local CLI (dry-run by default; pass `--push` to commit and push):

  ```sh
  ./scripts/publish-wiki.sh --repo bpcosta1/illuc
  ./scripts/publish-wiki.sh --repo bpcosta1/illuc --push
  ```

- Manual GitHub Actions workflow: run [`.github/workflows/publish-wiki.yml`](../.github/workflows/publish-wiki.yml) via **Actions -> Publish wiki -> Run workflow**.
