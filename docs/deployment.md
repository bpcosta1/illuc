# Self-hosting and releasing Illuc

For day-to-day operator documentation (options, custom version pins, backups, reverse proxy setup, and troubleshooting), see the [Self-Hosting Wiki](https://github.com/bpcosta1/illuc/wiki/Self-Hosting) (checked-in source in [`wiki/Self-Hosting.md`](../wiki/Self-Hosting.md)).

> Note: Until a remote repository is configured, `bpcosta1/illuc` is the provisional GitHub/GHCR repository slug derived from the active GitHub account (`bpcosta1`) and project name (`illuc`). Release CI automatically bakes `github.repository` into built images and rewrites release assets to match the publishing repository.

## Quick install

1. Download [`docker-compose.yaml`](../docker-compose.yaml) from `main` or a GitHub release into a dedicated directory. Keep the directory name stable because Compose derives project and volume names from it.
2. Run `docker compose up -d`.
   - On first start, the non-root one-shot `init` service (`10001:10001`) generates unique random `db_password` and `instance_password` files inside the persisted `secrets` Docker volume (`0600`) without writing secrets to container logs.
   - `db` (pinned `postgres:17-alpine`) reads `POSTGRES_PASSWORD_FILE` from `secrets` mounted read-only and stores database files in the `data` volume (`/var/lib/postgresql/data`).
   - `app` runs as non-root `10001:10001`, mounts `secrets` read-only, and listens at [http://127.0.0.1:8080](http://127.0.0.1:8080).
3. Obtain the generated initial instance password:

   ```sh
   docker compose exec app cat /run/illuc-secrets/instance_password
   ```

4. Optional overrides: create a `.env` file (`chmod 600 .env`, based on [`.env.example`](../.env.example)) to set `ILLUC_PASSWORD`, `DB_PASSWORD`, `ILLUC_IMAGE`, `ILLUC_BIND`, `ILLUC_PORT`, `ILLUC_UPDATE_CHECKS`, `ILLUC_UPDATE_REPOSITORY`, or `TRUST_FORWARDED_HEADERS`. Setting `ILLUC_PASSWORD` in `.env` overrides the generated password file while preserving the persisted database password.

5. For Android clients, place a reverse proxy with a trusted HTTPS certificate in front of `127.0.0.1:8080`, set `TRUST_FORWARDED_HEADERS=true`, and keep the instance on a trusted network or VPN.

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

- **Default floating installs (`:latest`, `:0`, `:0.1`, `:1`, `:1.2`)**: run `docker compose pull && docker compose up -d` with no file edits.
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
