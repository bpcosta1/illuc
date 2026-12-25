<img src="assets/icon.svg" width="64" height="64" alt="">

# Illuc

A self-hosted travel planner for web and native Android. Plan itineraries in a browser and carry a saved offline copy on your phone. Illuc uses individual user accounts with invite-only registration, private trips by default, and per-trip collaboration roles (`owner`, `editor`, and `viewer`).

Name days, collect saved places and schedule repeat visits with independent notes. Keep reservations linked to one or more stops and share tickets with individual trip members. Read the [storage and upgrade notes](docs/deployment.md#ticket-storage-and-upgrades) before updating an existing installation.

Maps use a keyless OpenFreeMap basemap and keyless public OpenStreetMap lookup (`osm`: Photon for search/autocomplete/reverse and Overpass for Explore POIs) by default, so you can search addresses, explore nearby places, enter coordinates, save places, and add them to an itinerary without a provider account. Set `ILLUC_GEOAPIFY_API_KEY` to upgrade search and POIs to Geoapify and enable routing, or connect your own regional data. The [map setup guide](docs/deployment.md#maps-and-place-providers) covers configuration, attribution, and what providers receive.

[Self-Hosting Wiki](https://github.com/bpcosta1/illuc/wiki/Self-Hosting) · [Self-hosting guide](docs/deployment.md) · [Architecture](docs/architecture.md) · [Design system](docs/design.md)

## Quick start

Run Illuc with Docker Compose using the single ready-to-use [docker-compose.yaml](docker-compose.yaml) (no `.env` file or manual edits required):

```sh
curl -fsSLO https://raw.githubusercontent.com/bpcosta1/illuc/main/docker-compose.yaml
docker compose up -d
docker compose exec app cat /run/illuc-secrets/setup_token
```

Open [http://127.0.0.1:8080](http://127.0.0.1:8080) and use the one-time setup token to create the initial administrator account. On first start, Illuc generates a unique random database password and a one-time setup token inside the `secrets` Docker volume without printing them to logs. Once setup is complete, administrators can provision accounts or generate single-use invitation links (standalone or tied directly to an owned trip), and trip owners can add existing accounts as editors or viewers.

To update a default installation later without editing any files:

```sh
docker compose pull && docker compose up -d
```

For configuration options (custom setup tokens, upgrading from legacy shared-password installs, reverse proxy headers, disabling update checks), image tag pinning (`:latest`, `:<major>`, `:<major>.<minor>`, `:<major>.<minor>.<patch>`, including `:0` on `0.x`), and backups, see the [Self-Hosting Wiki](https://github.com/bpcosta1/illuc/wiki/Self-Hosting) (checked-in source in [wiki/Self-Hosting.md](wiki/Self-Hosting.md)).

## Build from source

Use JDK 21, Bun 1.4.3 and Docker with the Compose plugin. The smoke test also uses Bash, OpenSSL, curl and jq. The Kotlin projects use their own Gradle wrappers. The Dockerfile packages the outputs of the first two commands.

```sh
(cd backend && ./gradlew check installDist)
(cd web && bun install --frozen-lockfile && bun run check && bun run test && bun run build)
docker build -t illuc:local .
./scripts/smoke.sh
```

To keep a local source-built instance, run `ILLUC_IMAGE=illuc:local docker compose up -d --wait` (or copy `.env.example` to `.env`, set `ILLUC_IMAGE=illuc:local`, and optionally set `ILLUC_SETUP_TOKEN` or `DB_PASSWORD`). Retrieve the generated one-time setup token with `docker compose exec app cat /run/illuc-secrets/setup_token` if you did not set `ILLUC_SETUP_TOKEN`, then open [http://127.0.0.1:8080](http://127.0.0.1:8080) to create the initial administrator account. The smoke test uses separate temporary Compose projects.

The Compose smoke test covers one-time administrator setup, invite-only account creation, private trip isolation, viewer role restrictions, authenticated map configuration, manual saved places, adding them to the itinerary, and persistence with the basemap disabled. The optional [regional fixture smoke test](docs/regional-maps.md#integration-check) also exercises local provider requests and serves a small vector tile.

With the Android SDK installed and `ANDROID_HOME` set, run the Android checks and build a debug APK.

```sh
(cd android && ./gradlew testDebugUnitTest lintDebug assembleDebug)
```

## Browser checks

With Node.js 24 available, run the same Chromium check as CI after building the image.

```sh
(cd web && bunx playwright install --with-deps --only-shell chromium)
BROWSER_TEST=1 ./scripts/smoke.sh
```

This completes initial setup on an isolated zero-config Compose instance, signs in, creates a trip with a booking, reloads the itinerary, opens the editor at phone width, and verifies persistence, invitation onboarding, role enforcement, and setup-token overrides. Set `ILLUC_SCREENSHOTS` to an absolute directory to save test screenshots.
