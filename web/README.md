# Illuc web

Run the [web build and checks](../CONTRIBUTING.md#build-and-test) once to install dependencies. From `web/`, run `bun run dev` and open <http://127.0.0.1:5173>. The [Vite configuration](vite.config.ts) proxies `/api` and `/health` to the local server on port 8080. Set `VITE_API_PROXY_TARGET` before starting Vite to use a different development instance.

## API changes

Edit [OpenAPI](../backend/openapi.yaml) first. Run `bun run api:generate` in this directory and review the [generated definitions](src/api/generated.ts) alongside [type aliases](src/api/types.ts) and the [HTTP client](src/api/client.ts). The sync check runs as part of `bun run check`. Review the Android DTOs whenever a wire format changes.

## Trip workspace

Use **Plan**, **Saved**, and **Bookings** to move around a trip. Open trip details from the title. Resize the list beside the desktop map or use **List / Map** on a phone. Confirm the destination and time zone when creating a trip. An undated trip opens in **Saved** with **Set dates**.

Bookings opens details from the selected event. The [Add dispatcher](src/components/trip/bookingsEntryPoints.ts) uses the existing booking editor for stays and transportation until the dedicated editors from [#3](https://github.com/bpcosta1/illuc/issues/3) are wired in. The [timeline projection](src/components/trip/bookingsTimeline.ts) currently splits confirmations using their linked stops. When dedicated transportation records are available it can project their segments directly.

## UI checks

Use the [design system](../DESIGN.md) and [shared asset credits](../assets/ui/PROVENANCE.md). Vitest uses the [DOM test setup](src/test/setup.ts). Map browser tests serve the built `dist/` directory, so rebuild after source changes. See [integration checks](../CONTRIBUTING.md#integration-checks) for both browser suites.
