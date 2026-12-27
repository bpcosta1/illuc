# Illuc backend

Use the [build and test commands](../CONTRIBUTING.md#build-and-test) to produce the Ktor distribution. Run `./gradlew ktlintFormat` from `backend/` to apply Kotlin formatting fixes. See the [architecture](../ARCHITECTURE.md) for package boundaries.

## Run Ktor separately

From `backend/`, point the process at a disposable PostgreSQL database. The example assumes a local database and user named `illuc`. Set `DB_PASSWORD` in the environment if required. The server applies [Flyway migrations](src/main/resources/db/migration) on startup.

```sh
export HOST=127.0.0.1
export JDBC_DATABASE_URL=jdbc:postgresql://localhost:5432/illuc
export DB_USER=illuc
export WEB_DIR="$PWD/../web/dist"
./build/install/illuc/bin/illuc
```

For a new database, set a private `ILLUC_SETUP_TOKEN` before starting and use it to create the first administrator. Compose handles this separately in the [container entrypoint](../scripts/docker-entrypoint.sh).

## Process configuration

[AppConfig](src/main/kotlin/app/illuc/backend/config/AppConfig.kt) validates the environment. These defaults apply when running outside Compose.

| Variable | Standalone behavior |
| --- | --- |
| `JDBC_DATABASE_URL`, `DB_USER` | Required PostgreSQL JDBC URL and database user. |
| `DB_PASSWORD` | Defaults to an empty password. |
| `HOST`, `PORT` | Default to `0.0.0.0` and `8080`. Use a loopback host for local development. |
| `WEB_DIR` | Defaults to `/app/web`. Point it at a built bundle to serve the SPA. |
| `ILLUC_VERSION` | Defaults to the packaged [product version](../VERSION) with a `-dev` suffix. |
| `ILLUC_UPDATE_REPOSITORY`, `ILLUC_IMAGE` | Unset by default. Update checks need a repository. The image reference identifies the update channel. |

For shared settings see [operator configuration](../docs/deployment.md#configuration-options) and [map providers](../docs/deployment.md#maps-and-place-providers).

## Contracts

[OpenAPI](openapi.yaml) defines endpoints, payloads and errors. The [contract tests](src/test/kotlin/app/illuc/backend/OpenApiContractTest.kt) and [integration tests](src/test/kotlin/app/illuc/backend/IllucApiIntegrationTest.kt) exercise the implementation. Follow the [client update steps](../web/README.md#api-changes) after changing it. The [map integration notes](maps-contract.md) explain routing, attribution and the gateway.
