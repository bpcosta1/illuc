# Trip planning design history

This review records the proposals and tradeoffs at `f624603`. Code links point to that revision. The seven images are concepts. For current behavior and decisions use [Architecture](../../ARCHITECTURE.md) and [Design](../../DESIGN.md).

## Follow-up verification

Android testing used an isolated server and emulator. After disconnecting the server and reopening the app, the saved trip and an image ticket opened locally. A 26-page PDF also opened offline with page navigation and zoom. This checks loss of server access. Before a public release, repeat the trip on a physical phone in airplane mode, test scanning at the intended display size and check routing against a live provider. Web ticket files and issuer links require a connection.

## What should feel simple

Ana saves a café to **Breakfast** and **Rainy day**. She writes “Try the custard tart.” She adds it to Tuesday, writes “Meet João at 09:00,” and visits again on Friday. Tuesday’s note belongs only to Tuesday’s visit. The café appears once in Saved and twice on the itinerary. Removing it from Breakfast leaves the other collection and both visits intact.

Next she books a museum for two people. She can file the confirmation before deciding where it fits in the day. When she adds the visit, its ticket is available from the timeline. Her companion opens their own copy offline. If Ana removes the visit to replan, she still has the tickets.

These two workflows should determine the navigation and the ownership of the data.

## One trip, three main destinations

| Destination | First thing visible | Primary actions |
| --- | --- | --- |
| **Itinerary** | Selected day, date, optional title and note, then the ordered timeline | Add a stop, move it, get directions, open a linked ticket |
| **Saved** | All places, search and collection filters, with planned days on each result | Save a place, organize it, add it to a day or visit again |
| **Bookings & tickets** | My next ticket when relevant, then upcoming reservations and unscheduled items | Add a booking or ticket, open the original, copy a reference, link to the plan |

Use **Map** as a view of Itinerary or Saved. Keep it alongside the list on wide screens and a single tap away on phones. Preserve the active day, collection, selection and scroll position across views. Keep members, dates, destination, description and offline management in the trip header or More. Show a visible offline status on Android. No extra Today tab.

In the original design the [web tabs](https://github.com/bpcosta1/illuc/blob/f624603c2e8994c5a6c3f90e8a896fa49138663e/web/src/views/TripDetailView.tsx) expose Saved directly, while [Android](https://github.com/bpcosta1/illuc/blob/f624603c2e8994c5a6c3f90e8a896fa49138663e/android/app/src/main/java/app/illuc/android/ui/maps/TripMapScreen.kt) puts it under Map. Web also swaps between [list](https://github.com/bpcosta1/illuc/blob/f624603c2e8994c5a6c3f90e8a896fa49138663e/web/src/components/trip/TripItineraryTab.tsx) and [map workspace](https://github.com/bpcosta1/illuc/blob/f624603c2e8994c5a6c3f90e8a896fa49138663e/web/src/components/trip/TripPlanWorkspace.tsx) implementations. Use the same day, stop, note, travel estimate and ticket data in both layouts. A compact row can show less, but opening it should reveal the same actions.

**Add stop** should work with just a title and the selected day. Offer place search, Saved and manual entry together. Show time and note inline. Choosing transport reveals departure and arrival fields. Choosing a stay reveals check-in and checkout. Keep “Link booking” visible without requiring the user to discover the manual address form. A planned train with no reservation belongs on the timeline. Offer a Transport filter there so users can still see every journey.

## Web and Android concepts

These seven static mockups follow Ana and João through a day in Porto. The map uses Illuc’s [Porcelain sample](../../mockups/map-themes/base-0.png). The walking route, times and reservations are illustrative. The trip cover is decorative. Places use names, addresses and notes with no stock thumbnails.

### Web

**Itinerary.** Ana names the day “Old town & riverside” and adds a reminder about the walk. The meeting note belongs to São Bento Station. The numbers and walking estimates connect the timeline to the map.

![Web itinerary with four numbered stops, three walking estimates, a day note and a routed map of Porto](web-itinerary.png)

**Saved.** Selecting Rainy day filters the list and map together. Two places already show their scheduled visits. Ana can add either of the other two without leaving the collection.

![Web Saved view showing four places in the Rainy day collection, their research notes and matching map pins](web-saved.png)

**Bookings & tickets.** Selecting the guided tour reveals one confirmation and two named tickets. The organizer can see who holds each file and jump back to the visit.

![Web booking list beside the Palácio da Bolsa reservation with separate tickets for Ana Costa and João Silva](web-bookings.png)

### Android

**From the plan to the street.** Map and List switch views within Itinerary. Selecting the fourth stop on the map brings its ticket and directions within reach.

| Itinerary | Map with a selected stop |
| --- | --- |
| ![Android itinerary with day selector, notes, walking times and a ticket shortcut](android-itinerary.png) | ![Android walking route with Palácio da Bolsa selected and actions for tickets and directions](android-map.png) |

**From an idea to admission.** Saved keeps research notes close to the places. Bookings puts Ana’s next ticket and its offline status above the complete reservation list.

| Saved | Bookings & tickets |
| --- | --- |
| ![Android Rainy day collection showing scheduled times and Add to day actions](android-saved.png) | ![Android Bookings screen with Ana’s offline ticket and the trip’s reservations](android-bookings.png) |

## Findings in the original implementation

1. **Moving a stop can lose its time or keep the wrong date.** [Web reorder](https://github.com/bpcosta1/illuc/blob/f624603c2e8994c5a6c3f90e8a896fa49138663e/web/src/views/TripDetailView.tsx#L323) and [Move stop](https://github.com/bpcosta1/illuc/blob/f624603c2e8994c5a6c3f90e8a896fa49138663e/web/src/components/MoveStopModal.tsx#L56) send null start and end. [Android](https://github.com/bpcosta1/illuc/blob/f624603c2e8994c5a6c3f90e8a896fa49138663e/android/app/src/main/java/app/illuc/android/ui/state/IllucViewModel.kt#L931) uses dedicated reorder and move operations. The [server move](https://github.com/bpcosta1/illuc/blob/f624603c2e8994c5a6c3f90e8a896fa49138663e/backend/src/main/kotlin/app/illuc/backend/trips/TripService.kt#L580) changes [day and position](https://github.com/bpcosta1/illuc/blob/f624603c2e8994c5a6c3f90e8a896fa49138663e/backend/src/main/kotlin/app/illuc/backend/trips/TripRepository.kt#L708) without shifting scheduled dates. The [integration test](https://github.com/bpcosta1/illuc/blob/f624603c2e8994c5a6c3f90e8a896fa49138663e/backend/src/test/kotlin/app/illuc/backend/IllucApiIntegrationTest.kt#L695) moves a timed dinner but checks only membership and order.
2. **Deleting a stop deletes its confirmations.** The [schema](https://github.com/bpcosta1/illuc/blob/f624603c2e8994c5a6c3f90e8a896fa49138663e/backend/src/main/resources/db/migration/V1__initial_schema.sql) requires a stop and reference code. The [write path](https://github.com/bpcosta1/illuc/blob/f624603c2e8994c5a6c3f90e8a896fa49138663e/backend/src/main/kotlin/app/illuc/backend/trips/TripRepository.kt#L743) deletes and reinserts the booking list. Attaching files to those child rows risks losing them on a routine edit.
3. **“Planned” is an inference.** [Web matching](https://github.com/bpcosta1/illuc/blob/f624603c2e8994c5a6c3f90e8a896fa49138663e/web/src/lib/savedPlaces.ts) can equate two venues at the same coordinates or match by name alone. Adding from [Saved](https://github.com/bpcosta1/illuc/blob/f624603c2e8994c5a6c3f90e8a896fa49138663e/backend/src/main/kotlin/app/illuc/backend/trips/TripService.kt#L391) copies notes once. Picking a [saved location in the stop editor](https://github.com/bpcosta1/illuc/blob/f624603c2e8994c5a6c3f90e8a896fa49138663e/web/src/components/StopFormModal.tsx#L490) only picks the location. The resulting notes are already independent, but the starting value depends on the path.
4. **The map can imply a journey the traveler never planned.** [Web](https://github.com/bpcosta1/illuc/blob/f624603c2e8994c5a6c3f90e8a896fa49138663e/web/src/components/trip/TripPlanWorkspace.tsx#L767) and [Android](https://github.com/bpcosta1/illuc/blob/f624603c2e8994c5a6c3f90e8a896fa49138663e/android/app/src/main/java/app/illuc/android/ui/maps/TripMapScreen.kt#L191) can draw direct connections. [Stop-based routing](https://github.com/bpcosta1/illuc/blob/f624603c2e8994c5a6c3f90e8a896fa49138663e/backend/src/main/kotlin/app/illuc/backend/maps/MapService.kt#L77) resolves the primary location. After a flight that can mean starting the next walk at the departure airport.

## Proposed model and behavior

### Days and scheduled stops

Keep the existing trip, membership, revision, ordered stops and local date/time/zone values. Add optional **day details** keyed by trip and local date, with title and note. Derive day numbers. Generate empty dates from the trip range as today, merging dates with details or stops. A named rest day survives deletion of its last stop. Include it in snapshots and store it separately on Android, which currently [rebuilds days from stops](https://github.com/bpcosta1/illuc/blob/f624603c2e8994c5a6c3f90e8a896fa49138663e/android/app/src/main/java/app/illuc/android/data/repository/IllucRepository.kt#L968).

- **Reorder** changes position only. If 14:00 now precedes 10:00, flag the conflict and let the user resolve it. Keep manual order.
- **Move to another day** leaves an untimed item untimed. For scheduled items preview the new local dates, preserving clock times, zones and overnight offsets. Offer explicit removal of times. Revalidate daylight-saving transitions and elapsed time. Require review of booked travel. Moving a plan never changes an issued reservation.
- **Change trip dates** previews affected days. Default to keeping calendar dates, flag items outside the range and offer to shift flexible plans together. Never silently move a confirmed flight.
- **Overnight travel and stays** have one editable record. Show arrival on the arrival day and checkout on the checkout day, with a link back to the same record. Show where the traveler is staying each night without duplicating hotel stops or adding unnecessary route points.

### Places, collections and visits

Keep a location as a snapshot of name, address, coordinates and provider identity. A trip’s **saved place** owns its research note. A **stop** owns the visit note and its own location snapshot. Add an optional link from a stop to the saved place. Allow many visits, including two on one day. Unsave detaches links and keeps visits intact. Replacing the venue on a visit clears or replaces the link. Renaming a visit does neither.

Use explicit links for planned badges. For older data suggest matches from reliable provider identities. Never silently merge by proximity, generic name or building. Use **Copy saved note** on request, with no automatic copying in either direction. Clearly label trip notes as visible to members.

Start with flat trip collections and many-to-many membership. **All**, **Unfiled**, **Planned** and **Unplanned** are filters. Restaurants and Parks can be category filters when metadata exists. A custom collection can mix categories. Save in one tap, then offer **Add to collection**. Distinguish **Remove from collection** from **Unsave from trip**. Deleting a collection removes only memberships.

### Travel between stops

The [route contract](https://github.com/bpcosta1/illuc/blob/f624603c2e8994c5a6c3f90e8a896fa49138663e/backend/maps-contract.md) already returns geometry and duration per leg. [Web](https://github.com/bpcosta1/illuc/blob/f624603c2e8994c5a6c3f90e8a896fa49138663e/web/src/components/maps/DayRoutes.tsx) and [Android](https://github.com/bpcosta1/illuc/blob/f624603c2e8994c5a6c3f90e8a896fa49138663e/android/app/src/main/java/app/illuc/android/ui/maps/MapRoutesPanel.kt) place calculations in separate controls. Web requires every stop to have coordinates. Android [filters missing points](https://github.com/bpcosta1/illuc/blob/f624603c2e8994c5a6c3f90e8a896fa49138663e/android/app/src/main/java/app/illuc/android/ui/maps/MapGeometry.kt#L44), so it can skip a stop.

- Automatically calculate the visible day when routing is enabled and online. Use the same result for the line and **12 min walk · 850 m** between rows, even with the map closed. Make walking the initial mode and let users change it per connection or skip it. Keep optimization explicit.
- Connect the previous exit to the next entrance. For a train, walk to the departure station and resume from the arrival station. Never walk the train segment. Use explicit endpoint coordinates where stop IDs resolve the wrong end. Break at missing locations, day boundaries and overnight gaps. Resume after an arrival on its actual day.
- Batch contiguous same-mode points within the 12-waypoint limit, overlapping the boundary point. Reuse matching geometry by provider, mode, ordered endpoints and coordinates when permitted. Discard stale responses after edits. Keep named saved routes as optional historical copies. Automatic calculations must not change trip revisions.
- Default self-hosting has routing off. With no valid route, show numbered pins, copyable addresses and **Directions** to an external app. Omit invented minutes and straight lines. On failure keep unaffected legs. Disclose automatic coordinate sharing and allow it to be disabled. Never send titles, notes or booking details.

### Bookings and tickets

**One page.** The old Transport view listed flights and transit, while Bookings listed references. A flight with two travelers can appear in both and still have no usable boarding pass. Group by reservation, with **Mine**, **Transport**, **Stays** and **Activities** filters. Show the next relevant ticket first, keep past items collapsed, and link back to each scheduled stop.

A **booking** belongs to the trip and can link to zero or more stops. One return reservation can cover two flights. One visit can have separate admission and tour bookings. Store a title, type, provider, optional reference, link, notes and any confirmed times. Show discrepancies with the plan. Unlinking or deleting a stop leaves the booking available. Allow adding a ticket with just a title and file or issuer link, creating its booking in the same action.

A **ticket** is what someone opens at the gate. Give it a label, original file or issuer link, optional relevant segment and holder(s). A booking reference alone is never a boarding pass. A single group PDF stays one file. Warn before sharing every page with an individual. Assigning a holder helps retrieval and does not transfer ownership with the issuer.

**Research.** [TripIt supports plan attachments](https://help.tripit.com/en/support/solutions/articles/103000063361-add-documents-to-a-trip) and [Wanderlog supports offline attachments](https://help.wanderlog.com/hc/en-us/articles/13545182856859-Download-trip-plan-for-offline-access). The [Louvre sells named tickets](https://contact.louvre.fr/hc/en-gb/articles/12197055657117-How-do-I-buy-a-ticket-online), making holder labels useful. [Ryanair describes offline access in its app and warns against stale passes](https://help.ryanair.com/hc/en-gb/categories/38653074432913-Digital-Boarding-Pass). [Ticketmaster refreshes some barcodes every 15 seconds](https://help.ticketmaster.com/hc/en-us/articles/26584309038353-Why-do-my-tickets-have-a-moving-barcode). This supports storing static originals and providing an **Open in issuer app** action. It does not establish how often Illuc users need each format.

**Release conditions for uploads**

- Separate holder from access. Default new files to the uploader and explicitly selected recipients, including viewers. Show who can open the file before sharing. A traveling parent may hold a child’s ticket. Keep existing shared references clearly labeled. Avoid exposing restricted links, filenames or codes through shared snapshots, logs or previews.
- Authorize every file read against current trip membership and file grants. Limit size and types to validated PDF, JPEG and PNG. Keep files outside public assets, include them in backup and restore, and test deletion and replacement. Follow [OWASP upload guidance](https://cheatsheetseries.owasp.org/cheatsheets/File_Upload_Cheat_Sheet.html).
- Download permitted originals separately from the snapshot. Show **Available offline** only after successful local verification. Distinguish missing, outdated and issuer-only items. Support full-screen viewing and zoom after a cold start. Clear private copies on sign-out or detected loss of access. Revocation cannot recall copies already offline.

### Place photos

Remove category, keyword and hash fallbacks from [web](https://github.com/bpcosta1/illuc/blob/f624603c2e8994c5a6c3f90e8a896fa49138663e/web/src/lib/photos.ts) and [Android](https://github.com/bpcosta1/illuc/blob/f624603c2e8994c5a6c3f90e8a896fa49138663e/android/app/src/main/java/app/illuc/android/ui/components/TravelPhoto.kt). Update the [design guidance](../../DESIGN.md) when implementing this decision. Use the space for time, title, address and notes. No empty image frame. Decorative trip covers are a separate choice.

Accurate candidates are possible without Google. [Overpass already receives tags](https://github.com/bpcosta1/illuc/blob/f624603c2e8994c5a6c3f90e8a896fa49138663e/backend/src/main/kotlin/app/illuc/backend/maps/OsmOverpassProvider.kt#L148). [OSM](https://wiki.openstreetmap.org/wiki/Key:wikimedia_commons) and [Geoapify Place Details](https://apidocs.geoapify.com/docs/place-details) can provide Wikimedia references. Illuc currently drops these fields. Later, opt in to an explicit Commons file or a [Wikidata image](https://www.wikidata.org/wiki/Property:P18) for the exact object. Skip ambiguous matches, category galleries, brand logos and missing [license or credit information](https://commons.wikimedia.org/wiki/Commons%3AReusing_content_outside_Wikimedia/en). Test actual coverage before enabling. Opening a trip should make no third-party image request by default.

## Original release sequence and acceptance checks

1. **Protect existing plans.** Run the same timed reorder, cross-day dinner move, overnight flight and hotel checkout on both clients. Verify dates and order after reload. Two editors should be able to recover from a stale revision without losing a draft.
2. **Complete the planning loop.** Create an undated trip, collect ideas, set dates, name an empty rest day, repeat a visit, remove a collection and unsave a place. Verify notes and scheduled visits survive. With routing off, complete the trip manually. With routing on, verify a 13-stop day, missing pin, failed leg and train arrival. Check that the map and timeline agree.
3. **Protect confirmations.** Migrate each existing reference to its own trip booking with its original ID and one stop link. Never merge by code alone. Test removing the last linked stop. Ensure older clients cannot delete shared bookings through legacy list replacement. Gate incompatible writes by client capability.
4. **Prove the phone works away from home.** Sync, enable airplane mode, restart Android and find today’s next stop, address, notes, stay and confirmation. Fail a refresh and retain the prior copy. Reconnect after membership removal and verify access disappears. Test a backup restore on a fresh instance.
5. **Ship files only when reliable.** With two travelers and a third viewer, test individual and group PDFs, a replacement, an issuer-only pass, denied downloads and offline opening. Until then ship **Bookings** with references and links and avoid promising offline tickets.

After these checks, prioritize improvements from actual trips. Defer email import, live flight updates, budgets, cross-trip libraries and AI editing. A future planner can use the same permission-checked actions, revision checks and change previews as a person. Keep ticket files out of planning input by default.
