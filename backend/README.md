# Illuc Backend

Standalone Kotlin/JVM Ktor backend for Illuc. It provides PostgreSQL persistence with versioned Flyway migrations, individual user accounts with invite-only registration, trip-level collaboration roles (`owner`, `editor`, `viewer`), a JSON REST API under `/api/v1`, readiness checks at `/health`, and static hosting for the built React SPA.

## Requirements

- **Java**: Builds and runs on **Java 21** (configured via Gradle JVM toolchain with automatic provisioning).
- **PostgreSQL**: PostgreSQL 15+ (tested against PostgreSQL 17).
- **Docker**: Required to run the PostgreSQL Testcontainers integration test suite (`./gradlew test`).

## Commands

Run all commands from `backend/`:

```bash
# Run automated unit, contract, and PostgreSQL integration tests
./gradlew test

# Build the standalone application distribution named "illuc"
./gradlew installDist

# Run the packaged distribution (outputs to build/install/illuc/bin/illuc)
./build/install/illuc/bin/illuc
```

## Environment Variables

| Variable | Required | Default | Description |
| --- | --- | --- | --- |
| `JDBC_DATABASE_URL` | Yes | - | PostgreSQL JDBC URL, e.g. `jdbc:postgresql://localhost:5432/illuc` |
| `DB_USER` | Yes | - | PostgreSQL database username |
| `DB_PASSWORD` | No | `""` | PostgreSQL database password |
| `ILLUC_SETUP_TOKEN` | Only before initial setup | - | One-time setup token used by `POST /api/v1/auth/setup` to create the initial administrator account (or supply via `ILLUC_SETUP_TOKEN_FILE`). Not required once at least one user exists. Legacy `ILLUC_PASSWORD` is ignored. |
| `ILLUC_SETUP_TOKEN_FILE` | No | - | Path to a file containing the one-time setup token (used by Docker Compose at `/run/illuc-secrets/setup_token`) |
| `ILLUC_VERSION` | No | `0.1.0-dev` | Version reported by readiness, discovery, and update checks. Release images supply the release version. |
| `ILLUC_UPDATE_REPOSITORY` | No | - | Public GitHub repository in `owner/repo` format used for periodic server-side release checks. Unset disables update checks (default for local builds and tests). |
| `ILLUC_UPDATE_CHECKS` | No | `true` | Enable or disable periodic release checks (`true` or `false`). Checks only run when this is `true` and `ILLUC_UPDATE_REPOSITORY` is set. |
| `ILLUC_IMAGE` | No | - | Full container image reference from Compose (for example `ghcr.io/owner/illuc:1` or `ghcr.io/owner/illuc:v1.2.0@sha256:...`), used to derive the release channel and whether the installation is pinned. |
| `PORT` | No | `8080` | HTTP port to bind (`1..65535`) |
| `HOST` | No | `0.0.0.0` | Interface address to bind |
| `WEB_DIR` | No | `/app/web` | Directory containing the built React SPA (`index.html` and static assets) |
| `SESSION_TTL_DAYS` | No | `30` | Bearer session lifetime in days (`1..3650`) |
| `DB_MAX_POOL_SIZE` | No | `10` | Maximum HikariCP connection pool size (`1..100`) |
| `TRUST_FORWARDED_HEADERS` | No | `false` | Set to `true` when running behind a trusted reverse proxy |

Example local run:

```bash
export JDBC_DATABASE_URL="jdbc:postgresql://localhost:5432/illuc"
export DB_USER="illuc"
export DB_PASSWORD="illuc_dev_password"
export ILLUC_SETUP_TOKEN="change-me-one-time-setup-token"
export WEB_DIR="/app/web"
./build/install/illuc/bin/illuc
```

On startup, Flyway automatically runs versioned SQL migrations from `src/main/resources/db/migration` before binding HTTP.

## API Overview

The full machine-readable contract lives in [`openapi.yaml`](openapi.yaml).

### System

- `GET /health` - Readiness check verifying PostgreSQL connectivity (`200` when ready, `503` when degraded).
- `GET /api/v1/info` - Unauthenticated discovery endpoint returning server name, version, supported `apiVersions`, `authMode` (`accounts`), `needsSetup`, and `registrationMode` (`invite_only`).
- `GET /api/v1/updates` - Administrator-only authenticated endpoint (`Authorization: Bearer <token>`) returning the cached `UpdateStatus` (`installedVersion`, optional `latestVersion`, `status`, `channel`, `pinned`, optional `releaseUrl`, optional `checkedAt`). Release checks run on a background schedule at startup and once every 24 hours against the public GitHub Releases API (strict stable SemVer releases with an uploaded `illuc-version.json` asset, respecting major/minor channels and never making per-request GitHub calls or auto-installing).

### Authentication, Accounts, Invitations, and Administration

- `POST /api/v1/auth/setup` - Verify the one-time setup token (constant-time comparison), create the initial administrator account, atomically assign any unowned legacy trips to that administrator, and issue an opaque bearer session token (`409 setup_already_completed` once initialized).
- `POST /api/v1/auth/login` - Verify username and PBKDF2-SHA256 password hash, enforce active account status, and issue a revocable opaque bearer token (stored in PostgreSQL as a SHA-256 hash only).
- `GET /api/v1/auth/session` - Inspect the authenticated session and user profile (`Authorization: Bearer <token>`).
- `GET /api/v1/auth/sessions` - List active sessions for the signed-in user only.
- `POST /api/v1/auth/logout` - Revoke the current session (`204 No Content`).
- `DELETE /api/v1/auth/sessions/{sessionId}` - Revoke one of the signed-in user's sessions by ID (`204 No Content`).
- `GET /api/v1/account`, `PATCH /api/v1/account`, `POST /api/v1/account/password` - Self-service profile view/update and password change (revokes all other sessions of the user).
- `GET /api/v1/users?q=...` - Search active user accounts by username or display name for adding collaborators to owned trips.
- `GET /api/v1/invitations/{token}` and `POST /api/v1/invitations/{token}/accept` - Public single-use registration invitation preview and acceptance (creates an active user account, optionally joins a trip, and returns a signed-in session).
- `GET /api/v1/admin/users`, `POST /api/v1/admin/users`, `PATCH /api/v1/admin/users/{userId}`, `POST /api/v1/admin/users/{userId}/reset-password` - Administrator account lifecycle management (includes last-active-admin protection and automatic session revocation on disable or password reset).
- `GET /api/v1/admin/invitations`, `POST /api/v1/admin/invitations`, `DELETE /api/v1/admin/invitations/{invitationId}` - Administrator single-use registration invitation management (standalone or scoped to a trip the admin owns; private trip titles are hidden from other admins).

### Trips, Memberships, and Offline Snapshots

All trip, membership, and itinerary endpoints require `Authorization: Bearer <token>` and enforce trip membership server-side (non-members receive `404 Not Found`; viewers receive `403 Forbidden` on writes).

- `GET /api/v1/trips` - List trips visible to the signed-in user with `role`, `owner`, `memberCount`, `stopCount`, and current `revision`.
- `POST /api/v1/trips` - Create a private trip owned by the caller (`201 Created`, returns `TripSnapshot` at `revision = 1`).
- `GET /api/v1/trips/{tripId}` - Fetch a coherent `TripSnapshot` (`REPEATABLE READ` transaction) containing trip metadata, role/owner/member count, ordered `days`, ordered `stops`, locations, local dates/times/time zones, notes, and `bookings`. Includes `ETag: "rev-<revision>"` and honors `If-None-Match` (`304 Not Modified`).
- `GET /api/v1/trips/{tripId}/snapshot` - Explicit snapshot alias of `GET /api/v1/trips/{tripId}`.
- `GET /api/v1/snapshot` - Consistent offline snapshot of all trips visible to the signed-in user in one transaction.
- `PATCH /api/v1/trips/{tripId}` - Edit trip metadata (`owner` or `editor`; `expectedRevision` required; omitted fields stay unchanged, explicit `null` clears nullable fields).
- `DELETE /api/v1/trips/{tripId}?expectedRevision=<n>` - Delete a trip and cascade-delete its stops, bookings, memberships, and map items (`owner` only; also accepts `If-Match: "rev-<n>"`).
- `GET /api/v1/trips/{tripId}/members`, `POST /api/v1/trips/{tripId}/members`, `PATCH /api/v1/trips/{tripId}/members/{userId}`, `DELETE /api/v1/trips/{tripId}/members/{userId}`, `POST /api/v1/trips/{tripId}/transfer-ownership`, `POST /api/v1/trips/{tripId}/leave` - Trip collaborator management, ownership transfer, and leaving a shared trip.

### Ordered Itinerary Stops and Bookings

- `POST /api/v1/trips/{tripId}/stops` - Insert a stop onto `dayDate` at optional 0-based `position` (appends if omitted), with optional `start`/`end` local moments (`date`, `time`, optional IANA `timeZone`), `location`, `arrivalLocation`, `notes`, and `bookings`.
- `PATCH /api/v1/trips/{tripId}/stops/{stopId}` - Update stop fields, bookings, or move to another `dayDate`/`position`. When changing the day, omitted times shift by the same number of calendar days. Explicit times or null take precedence.
- `POST /api/v1/trips/{tripId}/stops/{stopId}/move` - Atomically move a stop within the same day or across days and compact positions on both days.
- `POST /api/v1/trips/{tripId}/stops/reorder` - Atomically reorder all stops on a single `dayDate` by supplying an exact permutation in `stopIds`.
- `DELETE /api/v1/trips/{tripId}/stops/{stopId}?expectedRevision=<n>` - Delete a stop and compact remaining positions on that day (returns updated `TripSnapshot`).

### Day plans, collections, bookings and tickets

Paths below are relative to `/api/v1/trips/{tripId}`. Use the current revision for each mutation. Writes return the updated trip snapshot. See [OpenAPI](openapi.yaml) for payloads.

- `PUT /days/{date}` replaces the title and note of a local calendar day. A named day can have no stops.
- `POST /collections`, `PUT /collections/{collectionId}` and `DELETE /collections/{collectionId}` manage sets of saved place IDs. A place can appear in several collections.
- `POST /bookings`, `PUT /bookings/{bookingId}` and `DELETE /bookings/{bookingId}` manage trip reservations and their stop links. Removing a stop preserves the booking. Remove associated tickets before deleting a booking.
- `GET /tickets` lists the caller’s accessible ticket metadata. `GET /tickets/{ticketId}/file` downloads an authorized original. Both require a live session and membership. Shared snapshots include bookings but omit private tickets.
- `POST /bookings/{bookingId}/tickets` accepts a label, holder and recipient ID lists, plus an issuer URL or a base64-encoded PDF, JPEG or PNG of at most 8 MiB. Only the uploader and explicit recipients can read it. Setting a holder alone grants no access.
- `PUT /tickets/{ticketId}` replaces a ticket, retaining the source if omitted. The ID changes even on a permissions edit. Refresh the list and invalidate obsolete cached files. `DELETE /tickets/{ticketId}` removes an original. Both operations require the uploader to have edit access.

### Optimistic Concurrency Control (Stale Edits)

Every trip or stop mutation locks the trip row (`SELECT ... FOR UPDATE`), verifies `expectedRevision == currentRevision`, applies all changes atomically, and increments `revision`. If another device modified the trip first, the server rejects the stale write with `409 Conflict`:

```json
{
  "code": "stale_revision",
  "message": "Trip was modified since revision 2 (current revision is 3).",
  "expectedRevision": 2,
  "currentRevision": 3
}
```

### Error Format

All API errors return JSON:

```json
{
  "code": "validation_error",
  "message": "Request validation failed.",
  "fields": [
    { "field": "title", "message": "Must not be blank." }
  ]
}
```

### SPA Hosting and API 404 Behavior

- Requests under `/api` or `/api/*` that do not match an endpoint always return `404 Not Found` with JSON (and `405 Method Not Allowed` with JSON for unsupported methods on existing paths), never `index.html`.
- Existing static files inside `WEB_DIR` are served directly (with immutable caching for `/assets/*` and path-traversal protection). Missing files under `/assets/*` return `404`.
- All other `GET` deep links (for example `/`, `/login`, `/trips/<id>`) serve `WEB_DIR/index.html` with `Cache-Control: no-cache`.

## Module Structure

- `app.illuc.backend.config` - Environment configuration loading and validation
- `app.illuc.backend.db` - HikariCP connection pool, Flyway migrations, transaction helpers, readiness probe
- `app.illuc.backend.auth` - Local user accounts, PBKDF2-SHA256 password hashing, one-time setup bootstrap, single-use registration invitations, hashed opaque bearer tokens, per-user session revocation
- `app.illuc.backend.trips` - Trip lifecycle, trip roles and collaborator membership, transactional repository, and offline snapshots
- `app.illuc.backend.itinerary` - Ordered itinerary stops, local travel moments, locations, and booking validation
- `app.illuc.backend.maps` - Map configuration, provider adapters (Geoapify/local), geocoding, POI discovery, routing, and saved places/routes
- `app.illuc.backend.updates` - Periodic GitHub release checks, channel/pinning parsing, in-memory caching, and `GET /api/v1/updates`
- `app.illuc.backend.http` - Structured errors, `PatchValue` deserialization, validation, `/health`, `/api/v1/info`, and SPA serving

## Maps and saved trip data

The [maps contract](maps-contract.md) covers capability discovery, server-side providers,
attribution, privacy, and the saved places and routes included in trip snapshots.
