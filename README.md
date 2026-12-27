<img src="assets/icon.svg" width="64" height="64" alt="">

# Illuc

Plan a trip in the browser and carry a saved copy on Android. Illuc is a self-hosted travel planner with private trips, invite-only accounts and per-trip sharing. Collect places, schedule visits, plan routes and keep reservations and tickets together.

## Get started

Follow the [Docker Compose quick start](docs/deployment.md#quick-start) to run Illuc and create the first administrator. The default installation includes PostgreSQL and a web client. Search and place discovery work without an API key. See [map providers and privacy](docs/deployment.md#maps-and-place-providers) to enable routing or run your own regional services.

For your phone, [set up HTTPS](docs/deployment.md#reverse-proxy-and-android), then [install the Android APK](android/README.md#install-or-update). Save the trip before going offline. [Offline map tiles](android/MAPS.md#offline-basemaps) are a separate download.

Already running Illuc? Review [ticket storage](docs/deployment.md#ticket-storage-and-upgrades), [backups](docs/deployment.md#backups-and-restore) and [updates](docs/deployment.md#updating-illuc) before upgrading.

## Work on Illuc

- [Contributing](CONTRIBUTING.md) covers local builds, tests and preparing changes.
- [Architecture](ARCHITECTURE.md) explains the server, clients and data boundaries.
- [Design](DESIGN.md) describes the shared interface and platform conventions.
- [CI and releases](docs/ci-cd.md) covers versioning, publication and recovery.
- [Agent instructions](AGENTS.md) route automated work to the relevant files and checks.
