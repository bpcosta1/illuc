# Illuc v1 product review

**Hold v1.** A traveler should be able to save ten ideas, build two days that make geographic and temporal sense, and open the correct pass on the street. Today they can lose the city while searching, lose the identity of a chosen place, and lose track of which pass to present. Those failures matter more than the number of features.

[Six component studies](index.html) use an illustrative map, synthetic trips, times and results. These are design proposals. No app behavior changed.

## What I verified

- I reviewed the working tree, including unpublished changes, the supplied screenshots and the web, Android and server code. I built web and ran the synthetic maps browser suite. I inspected desktop and 320/390 px captures and ran a separate browser probe against the built UI. Android debug unit tests and assembly passed using JDK 21. I installed a separate debug package on an Android 14 emulator, signed in against a local fixture, inspected a trip, added search text in the editor and map, then removed the package and restored the normal debug build.
- In the same two-day example, New York is the destination and Lisbon to JFK is first. **Web Add stop and Android map Explore sent “Tower” centered at 38.77, -9.13 (Lisbon). Android Add stop sent 40.75, -73.98 (New York).** These are observed outgoing parameters. I did not query a production provider or verify its ranking. Web map search has the same departure-first risk by inspection.
- In web Add stop a test result with a name, street, coordinates and provider metadata saved with the street as the location name, a null address and no metadata. The stop title and coordinates survived. The existing browser test checks the title then closes the dialog. The selection bug needs a save and reload test.
- Android displayed “Saved offline” even with no basemap enabled. Only Itinerary, Saved places and part of Transports fit in the tab strip. On narrow web the trip heading, participants and tabs took three rows before the map. The side arrow, Map/Days control and separate hide-map action compete to change the same view.
- Other findings below are source review or design judgments. I did not test real POI coverage, physical-device graphics or scanners, airplane-mode recovery, live invitations, PostgreSQL upgrades or production deployment. Historical mockups are not evidence of shipped behavior.

## One workspace, three destinations

**Plan · Saved · Bookings** on both platforms. Keep those labels visible without horizontal scrolling. The title opens trip details. Back, a single members button and More complete the header. Remove the permanent counts, overlapping avatars, redundant branding inside a trip and duplicated titles. Keep the date range in trip details and the active date by the itinerary. Give long titles one line and expose the full title accessibly. Reconcile [the design guide](../../DESIGN.md) with the actual [web tabs](../../web/src/views/TripDetailView.tsx#L666) and Android. The current guide still asks for five.

| Moment | What should happen |
| --- | --- |
| First connection | Android asks for server, username and password. Put optional device naming and connection diagnostics under Advanced. Hide development URL advice in release. Distinguish invalid server, setup needed, unreachable and rejected login. An invitation explains whether an account is needed before offering Join. |
| New trip | Ask where first, suggest an editable title and destination time zone, confirm the zone and allow dates later. Manual names work without a provider. With no dates open Saved with “Set dates” and “Find a place”. Never quietly schedule for today. |
| Collect | A map tap, search result and saved row lead to the same place card. Save once, optionally file in several collections, or add directly. Show “Planned Sat” and allow a second visit. Keep personal planning notes separate from each visit. |
| Build | On desktop use the map beside a resizable day list. Phone gets one List/Map switch with a peek at the selected stop. Make the active date and insertion position obvious. Preserve scroll, selection, zoom and day across edit, back, rotation and tab switches. Desktop keyboard and Android Back dismiss the innermost surface first. |
| Travel | Open today in local time for an ongoing trip, otherwise resume the last planning day. Show the next action inline. Directions and the relevant pass must be reachable without opening a manager. Show when cached data last refreshed. |
| Finish | Keep past trips readable, with an explicit way to reclaim offline storage independently of deleting the trip. Avoid a deletion-first overflow menu. |

Keep the existing strengths. Saved places and repeat visits are separate, bookings can outlive deleted stops, offline Android snapshots are useful and zoomable maps are already central. Preserve manual entry, assistive reorder actions, attribution, private file access and revision checks.

## 1. Make geography dependable

![Two selected days on a low-noise map](compare.png)

**Remove Saved routes** from the planner, Saved, Android tools, and all create/view/delete paths for named routes. Keep useful geometry behind the scenes with its attribution and an invalidation key for provider, ordered endpoints and mode. Never show an old path after a move. Preserve old records through an export or migration window. Keep automatic estimates, external Directions and optional reorder preview. A walk someone deliberately plans is an activity with waypoints if that becomes necessary later.

The [web planner](../../web/src/components/trip/TripPlanWorkspace.tsx#L838) uses a single route color and [three grey pin colors](../../web/src/lib/maps.ts#L24). [Android](../../android/app/src/main/java/app/illuc/android/ui/maps/TripMapScreen.kt#L274) stops automatic day routing in All, and [the native layer](../../android/app/src/main/java/app/illuc/android/ui/maps/NativeTripMap.kt#L204) draws black or white. Coloring that layer alone will leave All empty.

- Separate **editing day** from **visible days**. Tap a date to focus. Days opens checkboxes and All. Comparing Saturday and Sunday must never redirect an addition to the wrong one. Give the primary action a date, e.g. “Add to Sat 15”.
- Use stable day identity across chips, timeline, route, arrows and pins. Start with blue, burnt orange, teal, purple and rose with light/dark variants. Add day numbers on the paths, stop sequence on pins and contrasting strokes under the lines. Offset shared segments and raise the focused path. Combine day and sequence in accessible names. For long trips, label and vary line patterns before recycling colors. Keep other controls neutral.
- Build each day independently with its own start. Show separate totals and clearly mark incomplete estimates. Never join days, draw a road to an overseas airport or invent a path across a missing coordinate. Fetch focused day first, reuse exact legs, limit concurrent requests and cancel obsolete work.
- **A fresh keyless install has no route engine.** [Current configuration](../../docs/deployment.md#maps-and-place-providers) enables lookup without enabling routing. Show ordered pins and Directions. Explain unavailable estimates once and expose provider health to the operator. Offer the existing regional router as an installation option. Keep a working non-routing path for v1.

### A city map first, a directory on demand

The current [web style](../../web/src/lib/mapStyle.ts#L45) gives nearly all enabled non-airport POIs one zoom threshold (13 on Balanced). [Android](../../android/app/src/main/java/app/illuc/android/ui/maps/MapAppearanceStyle.kt#L268) has the same broad grouping. Padding and rank alone cannot choose which classes deserve the map.

| Starting zoom range | Default detail for Balanced |
| --- | --- |
| Below 13 | Water, parks, district names, major travel hubs, trip pins. Cluster unplanned saves. |
| 13 to below 15 | A few defining landmarks and major stations. Suppress everyday retail, bus stops and dining. |
| 15 to below 17 | Attractions, museums, selected transit entrances and a small set of distinctive venues. |
| 17 and up | Cafés, shops, local services and smaller stops as space permits. |

Treat this as a testable starting point. Prioritize a selected pin, planned stops, active search results, saved places, then ambient labels. Reserve space around the route. Let Quiet and Detailed shift thresholds. Tapping Explore → Coffee should reveal cafés immediately even at a quieter zoom, with clustering and “Search this area”. Clear the temporary layer on exit. Never change device preferences to answer a one-off query.

Keep pale blocks, recognizable water, distinct green parks and sparse street names. Use 2D for fitting a whole day, a reversible 3D tilt for orientation and softened nearby buildings so the path remains legible. Retain a north reset. In low coverage use footprints. Bespoke towers, photos and editorial rankings require additional data. Do not promise universal landmark models.

**Keep MapLibre.** Both clients already extrude buildings. [MapLibre’s example](https://maplibre.org/maplibre-gl-js/docs/examples/display-buildings-in-3d/) uses OpenFreeMap, and [the vector schema](https://openmaptiles.org/docs/schema/#building) describes building fields. This is feasible with OSM-derived data. [Mapbox pricing](https://www.mapbox.com/pricing) currently includes 50,000 web map loads and 25,000 mobile monthly active users in the respective free tiers, then metered use. Search and routing have their own pricing. Switching renderers would leave the wrong search coordinates untouched.

### Search in the right place

![Scoped search and quick add](search.png)

Use one search policy for [web map](../../web/src/components/trip/TripPlanWorkspace.tsx#L529), [web form](../../web/src/views/TripDetailView.tsx#L1218), [Android Explore](../../android/app/src/main/java/app/illuc/android/ui/maps/TripMapScreen.kt#L1516) and [Android form](../../android/app/src/main/java/app/illuc/android/ui/screens/StopEditorScreen.kt#L1046).

1. Show an editable scope. An explicit area wins. Otherwise use the day’s chosen city, overnight stay or coherent cluster of local visits, then trip destination. Exclude long-distance departure outliers. For ambiguous multi-city days offer city choices. Airport and station endpoint lookup can search globally by code. Panning alone should never silently change scope.
2. Use that area for initial camera fit too. Give distant endpoints a “Show full journey” action. With no destination and no coherent cluster ask for a city or use Anywhere explicitly.
3. Request local candidates using provider-supported bounds or the local place index, alongside saved matches. Match names, partial words and aliases. Rank strong local text matches ahead of distant ones, deduplicate by identity and nearby normalized name, then use distance and importance as tie-breakers. Reordering the first six worldwide hits cannot recover a missing local result. Show “Search anywhere” for wider results and respect explicitly typed cities. Distinguish no matches from provider failure.
4. Maintain a selected place separately from typed text. [LocationSearch](../../web/src/components/maps/LocationSearch.tsx#L129) calls the selection handler and then the text change handler. [The editor](../../web/src/components/StopFormModal.tsx#L328) clears metadata and saved identity but preserves coordinates for nonblank text. A replacement must detach the old pin. A title edit must leave the pin alone. Test free text, saved and provider choices on both endpoints.

![Place preview and a conflict before insertion](discover.png)

Give each result a neighborhood, category, known address, source and two actions. Save is for later. Add to day previews the detour from the previous stop and to the next. Offer open hours or website only when available and trustworthy. Keep map exploration possible without dismissing a full editor.

## 2. Change the data model before polishing the editors

I would break the [shared six-value category](../../backend/openapi.yaml#L3181). It currently classifies both itinerary stops and reservations. Four entry points are enough. Only the first two are ordinary stops.

| Entry | Record and behavior |
| --- | --- |
| Activity | A visit with optional place, title, time, duration or end, notes. Includes sightseeing, shows, downtime and unlocated ideas. Pick a place first or type a title directly. |
| Food & drink | Same visit editor with a dining label, optional reservation and party information. Keep the distinction to support filtering and discovery. |
| Stay | A trip-level interval with a property, local arrival and departure dates, optional times and zone. The day menu preselects check-in. Also accessible without choosing a day. |
| Transportation | A trip-level journey with one or more segments. Each segment has mode, origin, destination, local dates, optional times, separate zones and optional carrier/service. Offer plane, train, bus, ferry/boat, car, and custom. Booking only by default when entered in Bookings. Offer “Show on itinerary” explicitly. |

Keep **Saved place** as a reusable idea, **Booking** as an independent confirmation linked to visits, stays or segments, and **Pass** as an access-controlled file or issuer link. A stay or journey can be tentative without a confirmation. Support a pass without a schedule. Ordinary walking, cycling, driving or subway connections are legs between visits. A reserved train is a journey. A food tour is an Activity. A free afternoon needs only a title or a day note. No separate Other, Flight, Transit, Note or Hotel stop is needed.

In Plan, use one Add surface. Make place search and recent saves immediately reachable for the default Activity path. A selected result can be added directly without going through the category grid. In Bookings, Add offers a reservation, stay, transportation, or file/link. Filing a PDF should only ask for the minimum needed to retrieve it. Hide advanced fields until relevant.

### A stay supplies an origin

![Trip-level stay and a derived morning leg](stay.png)

Current [web stay banners](../../web/src/lib/dates.ts#L494) and [Android itinerary](../../android/app/src/main/java/app/illuc/android/ui/screens/TripItineraryTab.kt#L286) are useful. [Web leg construction](../../web/src/lib/useDayTravel.ts#L30) and [Android routing](https://github.com/bpcosta1/illuc/blob/523269ebebdc954e4cd9d8cef8cea5ed1eba4e95/android/app/src/main/java/app/illuc/android/ui/state/IllucViewModel.kt#L2137) already understand arrivals. Add a derived origin without duplicating stops.

- Arlo Midtown, May 14 at 15:00 to May 18 at 11:00, supplies mornings **May 15, 16, 17 and 18**. No invented morning on May 14. Checkout time is a deadline, never a forced departure for the first visit. Missing times stay unknown. A date-only stay still works.
- Explicit day override wins. Otherwise use the unambiguous place the traveler slept. For an overnight train arriving before the first visit, offer the arrival station. For competing origins, overlaps or split groups ask which to use. On hotel-change day start at the prior property and show the next check-in separately. Gaps have no assumed hotel. Never infer a return unless selected.
- Show a compact origin row without a stop number, directions to the first located visit and a change action. Keep the first real visit numbered 1. No route on empty days. If a location is missing offer to pin it. Planned origin and current GPS location are distinct choices. [Android’s geo handoff](../../android/app/src/main/java/app/illuc/android/util/TripPlanningLogic.kt#L366) needs to preserve origin and mode where supported, otherwise label it “Open destination”.
- Warn if someone schedules a visit across a checkout or impossible transfer. Do not copy stay dates into each day. Editing a stay recomputes affected legs and retains deliberate overrides.

### Let the traveler tell whether a day works

- Add optional duration/end for every activity and meal. [Web hides end time](../../web/src/components/StopFormModal.tsx#L207) where [travel feasibility](../../web/src/lib/useDayTravel.ts#L58) needs it. Android already exposes End time. Support unscheduled order without manufacturing precise times.
- Persist the travel mode and optional manual duration for each ordered pair. [Web mode state](../../web/src/lib/useDayTravel.ts#L145) is temporary and [the picker](../../web/src/components/trip/TravelLegConnector.tsx#L68) depends on a successful route. Keep mode changes and manual transit time possible when walking fails. A New York day needs a subway option even before live transit is available.
- Warn before insertion, move or date shift. An 11:00 end, 18-minute transfer and 11:10 timed entry means eight minutes late. Show the arithmetic and let the user shorten the visit, change transport, move a flexible item or keep the conflict. Unknown duration means uncertainty. Preserve the original reservation when a visit moves. Never silently rebook it.
- Treat fixed versus flexible as explicit scheduling intent. Compare instants with valid time zones, display local times and show the next-day offset. [Server validation](../../backend/src/main/kotlin/app/illuc/backend/itinerary/ItineraryValidator.kt#L75) needs an explicit rule when only one endpoint has a zone. Ask for the missing zone before claiming feasibility. Include daylight saving gaps and repeated clock times.

## 3. Make the right ticket the easiest thing to open

![Compact trip header and one chronological booking list](bookings.png)

The screenshot uses three surfaces for the same flight. The highlighted ticket, selected row and open detail all repeat it. A five-day span belongs to the reservation, not the outbound flight. [The current web view](../../web/src/components/trip/TripBookingsTab.tsx#L883) also conflates bookings, ticket records and files.

Use a chronological list with the next relevant pass inline once. One Add action. Open details only on selection, as a drawer on desktop or a sheet on phones. Put reference, copy, private sharing, file size and management there. Offer “Mine” when several travelers exist. Label links separately from downloaded originals. Group outbound and return under one confirmation in details. Timeline shortcuts open the correct segment directly.

1. **Correct person, correct segment, correct time.** Filter authorized records, prefer this holder and the selected event, rank by the next usable instant, then consider cached availability. Support a pass covering several segments or an explicit validity interval. When uncertain, show a labeled chooser. [Web](../../web/src/components/trip/bookingsModel.ts#L374) uses the booking date bucket. [Android](../../android/app/src/main/java/app/illuc/android/ui/maps/TripMapScreen.kt#L485) can prefer another person's downloaded file over mine. Being allowed to view a companion’s pass does not make it mine.
2. **Preserve booking links on failure.** [Android upload](https://github.com/bpcosta1/illuc/blob/523269ebebdc954e4cd9d8cef8cea5ed1eba4e95/android/app/src/main/java/app/illuc/android/ui/state/IllucViewModel.kt#L2028) can replace the parent booking’s linked stops before uploading. [Web](../../web/src/components/trip/TicketFormModal.tsx#L357) also saves booking changes before file completion. Separate pass associations from reservation links and stage the change until it can commit, with idempotent retry and clear recovery. Failed return-pass upload must leave the outbound association intact.
3. **Make removal possible without disclosing originals.** Only an [eligible uploader](../../backend/src/main/kotlin/app/illuc/backend/tickets/TicketService.kt#L119) can delete a file. [Bookings with files cannot be deleted](../../backend/src/main/kotlin/app/illuc/backend/trips/TripRepository.kt#L1573). After demotion or departure give owners an archive/detach path and define private-file retention. Do not grant the owner implicit access.

## 4. Finish the phone and collaboration flows

![Optional transport and offline readiness](transport.png)

- **Offline means what is available.** Android should separately report itinerary, pass files and map coverage. [Bounds](../../android/app/src/main/java/app/illuc/android/ui/maps/TripMapScreen.kt#L1554) include distant airports and saves, which can exceed [pack limits](../../android/app/src/main/java/app/illuc/android/ui/maps/OfflineMaps.kt#L66). Offer city, day or visible region, with size and exclusions before download. Recheck coverage after edits. Keep existing packs. Web should state when originals need connectivity.
- **Sharing must be reversible.** Default invitations to Viewer. Distinguish account creation from trip membership. Android should open the actual admin path or explain browser setup. Show what an editor can change, who can see shared notes and who can open each file. Confirm removal and offer to revoke active invitation links in the same step. [Reusable links](../../backend/src/main/kotlin/app/illuc/backend/trips/TripService.kt#L486) can otherwise let a removed account rejoin. Revoke local private copies at next successful sync.
- **Preserve work in a shared trip.** [Web draft restoration](../../web/src/components/StopFormModal.tsx#L110) must retain the original revision and all link edits. If another traveler changed the record, show their values and the draft before reapplying. Keep a failed save visible on both clients. Clearly label read-only offline state. Full offline collaborative writes can wait.
- **Phone ergonomics.** Keep Save and Cancel reachable above a keyboard, use date plus day in accessibility labels, 48-unit targets, visible focus, reduced motion, non-color route cues and a textual alternative to map controls. Check 320 and 390 px, long titles, both themes, large font and Android Back. Make it possible to move a stop without dragging. Ensure the final row clears the floating dock.

## Release order and acceptance

| Order | Work | Pass condition |
| --- | --- | --- |
| 1 · Blocker | Place identity, search scope, camera | On a LIS to JFK fixture both map and editor on both clients send New York context. Given local tower candidates, local results lead. Explicit Lisbon search works. Save, reopen and replace a pin without losing metadata or reusing stale coordinates. |
| 2 · Blocker | Ticket integrity, sharing, stale edits | Two travelers, one round trip, two PDFs, one event. Open each correct pass at the proper time. Fail an upload, remove an uploader, revoke a link, resume a stale draft. No silent loss, unexpected access or duplicated booking. |
| 3 · Core v1 | New domain, quick add, stays, schedules | Create an undated trip, save ideas, set dates, add a four-night stay, switch hotels, include a flight only in Bookings. Route from the correct place, move a visit and detect a conflict across clients. |
| 4 · Core v1 | Three tabs, map clarity, comparison | Compare nonconsecutive days and overlapping streets in light, dark and grayscale. Verify different colors, labels, correct route gaps, no Saved routes UI, no remote airport dominating fit. Repeat with disabled routing and an unavailable provider. |
| 5 · Release gate | Offline and installation | Upgrade a populated v0 copy. Cold-start a physical phone in airplane mode, open the correct pass, scan it and pan within a downloaded region. Reconnect after permission changes. Verify backup restore, signed upgrade, narrow web and assistive navigation. |

**Migration.** Keep IDs, original values and associations. Map Other to Activity, Flight to plane, Transit to an unspecified travel mode until confirmed. Convert lodging with valid dates to stays. Retain incomplete records for review, never invent a checkout. Keep existing visible journeys visible. Split booking classification from the stop enum. Version the contract or negotiate capabilities so older installed phones cannot silently drop fields. Backfill once, verify record counts, links and grants, rehearse rollback. Update OpenAPI, generated web types, Android DTOs and Room together.

**Scope after v1.** Postpone hand-modeled landmarks, crowd reviews, full live public transport, AI planning, optimization as a primary action, expenses, a standalone route library and offline multi-user editing. The differentiator is that the map tells you where the day happens, whether it fits, and how to get to the next stop.
