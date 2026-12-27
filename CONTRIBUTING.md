# Contributing to Illuc

Start with the [architecture](ARCHITECTURE.md) for a change that crosses clients or the [design system](DESIGN.md) for UI work. Use a disposable database and synthetic trips for local checks. Keep your own Compose installation and its volumes separate.

## Build and test

Run commands from the repository root unless a guide says otherwise. Use JDK 21, Bun 1.4.3 and Docker with Compose. The documentation and release checks use Git and Python 3. The Gradle wrappers live in separate projects. Install the [Android prerequisites](android/README.md#requirements) for mobile work. CI pins tooling in [the verification workflow](.github/workflows/ci.yml).

Run the lines relevant to your change. The first two produce everything the Dockerfile copies.

```sh
(cd backend && ./gradlew check installDist)
(cd web && bun install --frozen-lockfile && bun run check && bun run test && bun run build)
(cd android && ./gradlew testDebugUnitTest lintDebug assembleDebug)
```

- **Backend** runs Kotlin lint, unit, OpenAPI and PostgreSQL integration tests. Docker must be running for Testcontainers. See [running Ktor separately](backend/README.md).
- **Web** checks generated types, TypeScript and ESLint before tests and the production build. See [local web development](web/README.md).
- **Android** runs debug unit tests and lint and produces the [debug APK](android/README.md#build-and-verify). Release signing is separate.
- **Documentation**. Run `python3 scripts/test_docs.py` for local links, headings and wiki navigation. Check the rendered result for any edited tables or images.
- **Automation**. Run `python3 -m unittest discover -s scripts -p 'test_*.py'` and `actionlint` for workflow changes. Run `bash -n` on each changed shell script. See [CI and releases](docs/ci-cd.md) for versioning and recovery.

## Integration checks

After building the backend and web client, package them and exercise an isolated Compose project. The scripts use Bash, OpenSSL, curl, jq and coreutils.

```sh
docker build -t illuc:local .
./scripts/smoke.sh illuc:local
```

The smoke test covers setup, private trips, sharing, permissions, persistence and configuration overrides. For a persistent **development** installation in a separate Compose project, use `ILLUC_IMAGE=illuc:local docker compose up -d --wait` and follow [first sign-in](docs/deployment.md#quick-start).

For UI or map changes, use Node.js 24 and run the following after building the web bundle and image. The first test uses synthetic API fixtures. The second runs the browser against the packaged app and includes the Compose smoke test above. Set `ILLUC_SCREENSHOTS` to an absolute directory to save captures.

```sh
(cd web && bunx playwright install --with-deps --only-shell chromium && bun run test:maps-browser)
BROWSER_TEST=1 ./scripts/smoke.sh illuc:local
```

For the regional overlay, run the [regional fixture check](docs/regional-maps.md#integration-check). For cross-client changes, create an overnight flight and reorder stops in the browser. Refresh Android, restart it offline and verify dates, order, reservations and authorized tickets. Reconnect after removing access and verify the next sync removes private data.

## Submit a change

Use the [commit convention](docs/ci-cd.md#commits-and-version-bumps) so Release Please can classify the change. Explain the behavior, include test results and call out migrations, compatibility concerns and any checks you could not run. Include UI captures when they help reviewers. Keep version changes in the release PR.

## Maintain the docs

Edit the guide that owns the subject and link to it from other pages. Keep user instructions in [deployment](docs/deployment.md), contributor commands here, wire formats in [OpenAPI](backend/openapi.yaml), and design history in the [trip planning review](docs/trip-planning/README.md). Preserve upstream notices and [asset provenance](assets/ui/PROVENANCE.md).

The [wiki navigation](wiki/) and deployment guide publish together. Preview the page list with `./scripts/publish-wiki.sh`. A maintainer can publish with the manual [Publish wiki workflow](.github/workflows/publish-wiki.yml) or `./scripts/publish-wiki.sh --push` after initializing the GitHub wiki. Publishing replaces the wiki's top-level Markdown pages.
