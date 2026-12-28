# Illuc UI review and design file

Open [Illuc.fig](Illuc.fig) by importing it into Figma. The [screen gallery](index.html) also works locally. Pick a platform and a screen or use the arrow keys to step through the designs. For a side-by-side comparison in the design file, start on page 02 with Plan, then open page 04 for passes and page 06 for Settings.

The review covers the current [web client](web-review.md) and [Android app](android-review.md). The frames propose changes. The example uses synthetic travelers, a May 2027 trip to Porto and a sample entry pass. No account data, original tickets or remote map requests are required.

## Decisions for the next iteration

Prioritize access to bookings and safe recovery. A traveler at a gate needs to know whether a file will open. A person working on a shared trip needs to know which changes will survive a retry. The next priority is making the action's scope visible, particularly when a day, a trip and a device all have settings.

| Task | Keep visible | Put in a menu or detail view | Reason |
| --- | --- | --- | --- |
| Open or create a trip | Featured trip, upcoming list, Past trips and New trip | Web account menu contains Settings and Sign out. Android opens Settings directly. | Trip creation stays reachable. An empty index appears only after a successful load. |
| Work within a trip | Back, title with chevron, Members, More and Plan / Saved / Bookings | Title opens Details. Keep a labeled Details fallback and Settings shortcut in More. Android also offers Refresh and Available offline there. Put owner deletion inside Details. | Keep one members entry. Separate sign-out from trip actions and distinguish leaving a trip from deleting it. |
| Plan a day | Date, Add stop, origin, times and numbered rows | Add stop opens four categories. Row More contains Edit, Link booking, move controls and Delete. Put the transport mode on the connection between stops. | An action stays close to the date or leg it changes. Moving never requires dragging. |
| Collect ideas | Save a place, collection filters and Set dates for undated trips | Put scheduling and collection changes on the saved place. Allow manual entry after failed lookup. | People can collect places before they commit to travel dates. |
| Explore a map | Search, Explore, Map days, Fit pins and one List / Map switch on phones | Group camera and route display under map controls. Link to persistent Map appearance from there. | Keep temporary results separate from saved places and device preferences. Reserve space for credits and system gestures. |
| Retrieve a pass | One next-pass action in its event, date, holder and real file status | Add opens Reservation, Stay, Transportation or File or link. Details contain copy, sharing, linked events and ticket actions. | A link, a server file and a downloaded original have different availability. A holder and a recipient can be different people. |
| Manage access | Roster with current role, invitation action when permitted | Change roles from a named row. Confirm ownership transfer, removal and departure separately. | Instance admins do not automatically own trips. Viewer and offline states need different explanations. |
| Recover a draft | Error beside the affected work, preserved values and Retry | Review changes compares the latest saved fields with the draft. Confirm discard explicitly. | A collaborator's new time can survive when another traveler reapplies a note. |

### Settings by scope

- **Web** keeps Account, Devices, Appearance and Instance. Use a sidebar on desktop and a list on narrow screens. Keep credentials and profile changes in Account, session revocation in Devices, device preferences in Appearance, and server details in Instance. Users and Invitations require admin privileges.
- **Android** keeps the settings shortcut on My trips, with search, account identity and a single destination for each preference. Put Reduce transparency in Appearance. Keep Map appearance and Travel estimates independently discoverable. Put Sign out last with a warning about local data.
- **Trip and device offline controls** serve different decisions. Trip Details shows whether this trip is ready, including itinerary freshness, verified originals and stop coverage. Offline maps manages stored areas across trips. Link directly from incomplete coverage to the download flow.

## Working with the file

The ten pages contain a cover, eight groups of screens and the component library. There are 85 desktop web frames at 1360 × 900, 89 mobile web frames at 390 × 844 and 88 Android frames at 390 × 844. Platform-specific screens account for the differences. Page 08 includes representative night states.

| Page | Frames | Review focus |
| --- | ---: | --- |
| 01 Trips and access | 38 | Setup, sign-in, invitations, loading and failures, creation and undated trips |
| 02 Daily plan | 59 | Day selection, categories, visit editors, overnight journey, pickers, movement, conflicts and viewer mode |
| 03 Saved and discovery | 35 | Collections, scheduling, search, map tools, day selection and missing routes |
| 04 Bookings and passes | 31 | Feed, Mine, drawers, sheets, file access, offline messaging and pass viewer |
| 05 Sharing and recovery | 45 | Members, permissions, role transfer, drafts and destructive confirmations |
| 06 Settings | 32 | Personal, device, map and administrator settings |
| 07 Offline | 5 | Android cached plan, readiness, packs, progress and coverage |
| 08 Night | 17 | Dark trips, plan, map, editor, bookings and appearance |

Edit the 99 main components on page 09 for shared changes, or override text on individual instances. Select a photo or the map rectangle to replace its fill. Markers, the route, controls, icons and text are separate layers. The [illustrative Porto map](map.svg) is available as source artwork. The file uses fixed-size compositions with example states. It does not simulate navigation, auto-layout reflow or live routing.

**Alternative import**. The [local development plugin](Illuc-plugin.zip) builds the same screens and components on one blank page. Unzip it, import its manifest through Figma Desktop's development plugin menu and run Illuc design suite on a blank page. Components appear above the screen grid. Use this route if the multi-page import is unavailable. The plugin declares no network access.

## Evidence and limits

The web check included synthetic browser walkthroughs, desktop and phone captures, unit tests, type checking and lint. The Android review used implementation sources. Device interaction, TalkBack, font scaling and cold starts offline still need hands-on verification. The platform reviews give specific test cases. The review found an outdated synthetic walkthrough, which was updated in [ux-browser.ts](../../web/scripts/ux-browser.ts). Product code is unchanged.

The file was exported and reopened using OpenPencil. The build checks page and frame dimensions, component counts, image presence, selected icon transparency, layer bounds and gallery text widths. Sample frames were rendered from the reopened file. The plugin was exercised with a local compatibility layer. Direct Figma import and a hosted workspace were unavailable during this review.

### Rebuild

Run from this directory with the web project's Playwright dependencies and Chromium installed, Node 24, ImageMagick and zip. Install the two build dependencies locally with `npm install --no-save --package-lock=false @open-pencil/core@0.19.0 @open-pencil/scene-graph@0.19.0`. Run `node build.mjs` to regenerate the file, gallery and plugin. Edit [design.mjs](design.mjs) for shared geometry, copy, colors, and platform-specific variants. The gallery template is [gallery.html](gallery.html) and the plugin renderer is [native.js](native.js).

The [shared design guide](../../DESIGN.md) and [asset notices](../../assets/ui/PROVENANCE.md) apply. The local map includes a subset of Inter under the [SIL Open Font License](../../assets/ui/OFL.txt). Trip cover art and the plane mark come from Illuc's bundled assets.
