# Illuc web

Run the [web build and checks](../CONTRIBUTING.md#build-and-test) once to install dependencies. From `web/`, run `bun run dev` and open <http://127.0.0.1:5173>. The [Vite configuration](vite.config.ts) proxies `/api` and `/health` to the local server on port 8080. Set `VITE_API_PROXY_TARGET` before starting Vite to use a different development instance.

## API changes

Edit [OpenAPI](../backend/openapi.yaml) first. Run `bun run api:generate` in this directory and review the [generated definitions](src/api/generated.ts) alongside [type aliases](src/api/types.ts) and the [HTTP client](src/api/client.ts). The sync check runs as part of `bun run check`. Review the Android DTOs whenever a wire format changes.

## Trip workspace

Use **Plan**, **Explore**, **Saved**, and **Bookings** to move around a trip. With a trip tab focused, use Left and Right to switch sections, Home for Plan and End for Bookings. Open trip details from the title. On desktop, drag the itinerary divider to switch between the default width and an even split where space allows. Drag farther toward either edge to hide the list or expand it to full width. With the divider focused, use the arrow keys to step between sizes, Home for the default width, and End for full width. Double-click the divider to reset to Default. When the list is hidden, click the slim handle on the left edge or drag it to the right to reopen Plan or Saved at its previous width. You can also focus the handle and press Enter or Space. Use **Show map** to return to the previous split. On a phone, use **List / Map**. **All days** shows the whole itinerary, and **Map tools** controls which days appear on the map independently. Press Ctrl+K or Command+K to focus place search. Confirm the destination and time zone when creating a trip. An undated trip opens in **Saved** with **Set dates**.

Open **Explore** to find ideas for the destination or a day. From **Plan**, use the compass beside a stop to find places nearby. Save an idea for later, or add it to a dated plan. Scheduling a place removes it from suggestions across the trip. Dismissing an idea only hides it for you. You can restore it from the dismissed list. **Clear filters** keeps the selected day or destination. See [trip recommendations](../backend/maps-contract.md#trip-recommendations) for how suggestions work.

Open **Planner** beside a day’s travel summary to compare schedules. Choose which timed visits can move. Untimed visits are flexible, and bookings stay fixed. **Preview changes** compares the current and suggested stops, travel estimates and any warnings. On a wide screen, the map uses a dashed line for the current route and a solid line for the suggested route when available. Choose **Apply changes** to update the shared itinerary. Preview again if someone edits the trip or the preview expires.

To replan on the go, choose **Update progress** in a stop’s menu, then **Done**, **Delayed** or **Skip**. Enter the new local departure for a delay. A skipped stop stays in the list and can be reset. Review any suggested fixes before applying. When the hourly forecast shows rain, use **Explore indoor places** to find alternatives.

Use **Explore gap** in **Plan** when two timed visits have time to spare after travel. Select an idea and adjust its visit duration in 15-minute steps. Plan checks the entire visit against known opening hours, including any wait for opening. Verify hours yourself when they are unavailable. A known overrun or closure blocks adding that visit. When walking routes are available, the map shows the detour alongside the direct route and Plan shows the projected arrival and time to spare or overrun. **See all ideas** opens filters beside the itinerary on desktop. On a phone, drag the ideas sheet to resize it and use its map button to inspect the detour. **Add to gap** opens the visit editor with the place, date, and duration filled in. The editor also fills in the start time when the route and itinerary timing support it. Save the visit to update the itinerary.

The day summary shows time by travel mode and a weather pill when enabled on your server. Select a day's weather pill or a stop's rain or storm cue for hourly details, seasonal averages on distant dates, and attribution. Choose a travel estimate between stops to change modes, enter a transit time or open directions. Expand a missing time or duration to see what needs attention. Confirmed conflicts show their details immediately.

In **Settings**, use **Appearance** for theme, reduced transparency, and temperature units (`Auto`, `Celsius`, or `Fahrenheit`). **Maps & directions** has a local map preview, style and label controls, and the preferred directions app. These preferences stay in this browser.

Bookings opens details from the selected event. The [Add dispatcher](src/components/trip/bookingsEntryPoints.ts) uses the existing booking editor for stays and transportation until the dedicated editors from [#3](https://github.com/bpcosta1/illuc/issues/3) are wired in. The [timeline projection](src/components/trip/bookingsTimeline.ts) currently splits confirmations using their linked stops. When dedicated transportation records are available it can project their segments directly.

## UI checks

Use the [design system](../DESIGN.md) and [shared asset credits](../assets/ui/PROVENANCE.md). Vitest uses the [DOM test setup](src/test/setup.ts). Map browser tests serve the built `dist/` directory, so rebuild after source changes. See [integration checks](../CONTRIBUTING.md#integration-checks) for both browser suites.
