# Illuc web

Run the [web build and checks](../CONTRIBUTING.md#build-and-test) once to install dependencies. From `web/`, run `bun run dev` and open <http://127.0.0.1:5173>. The [Vite configuration](vite.config.ts) proxies `/api` and `/health` to the local server on port 8080. Set `VITE_API_PROXY_TARGET` before starting Vite to use a different development instance.

## API changes

Edit [OpenAPI](../backend/openapi.yaml) first. Run `bun run api:generate` in this directory and review the [generated definitions](src/api/generated.ts) alongside [type aliases](src/api/types.ts) and the [HTTP client](src/api/client.ts). The sync check runs as part of `bun run check`. Review the Android DTOs whenever a wire format changes.

## UI checks

Use the [design system](../DESIGN.md) and [shared asset credits](../assets/ui/PROVENANCE.md). The trip workspace uses three top-level destinations (**Plan**, **Saved**, **Bookings**), clickable trip titles for details, resizable desktop list/map panels, a single phone **List / Map** switch, and chronological Bookings with an on-demand details drawer. Vitest uses the [DOM test setup](src/test/setup.ts). Map browser tests serve the built `dist/` directory, so rebuild after source changes. See [integration checks](../CONTRIBUTING.md#integration-checks) for both browser suites.
