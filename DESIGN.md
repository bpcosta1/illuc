# Illuc design system

The Illuc Index theme uses black, white and neutral greys for controls, text and maps. Keep photos in full colour. Make the next action clear on each screen.

## Identity

Pair the folded paper plane from [the app icon](assets/icon.svg) with a bold, tightly spaced "Illuc" wordmark. Draw secondary icons with rounded ends and 1.75 to 2 unit strokes on a 24 unit grid. Avoid emoji as controls.

Use the [bundled travel photos](assets/photos/drawable-nodpi) as decorative trip covers only. Keep place and stop rows compact, with titles, addresses and notes. Omit the photo area entirely when there is no verified image. Opening a trip should never contact an image service.

## Shared tokens

| Role | Light | Dark |
| --- | --- | --- |
| Canvas | #FFFFFF | #101010 |
| Surface | #FFFFFF | #191919 |
| Primary text | #111111 | #FAFAFA |
| Secondary text | #626262 | #BBBBBB |
| Divider | #E3E3E3 | #373737 |
| Action | #111111 | #FAFAFA |
| On action | #FFFFFF | #111111 |
| Selected | #ECECEC | #333333 |
| Error | #222222 | #FFFFFF |

- Use Inter for interface text, with the system sans serif as a fallback. Bundle the font and its licence so it works offline. Use 32/38 bold for page titles, 22/28 semibold for sections, 16/24 for body, 14/20 medium for controls and 13/18 for metadata. Sizes are CSS pixels or scalable sp. Use tabular numerals for times and monospace for booking references.
- Space on a 4 unit grid. Use 16 unit phone gutters, 24 to 40 on desktop, 16 to 24 within cards. Corners are 12 for fields, 24 for large surfaces and pill shapes for primary actions and compact selections. Keep shadows soft.
- Reserve glass strictly for controls floating over a real background layer (scrolling content, maps, photos, or dimmed contextual menus): floating top-bar chrome (Back, Settings, trip header controls), bottom floating docks and CTAs (New trip, the Android List/Map lens and contextual action orb), map and photo overlays (including the map appearance preview toggle), and contextual menus. On Android, always pass a recorded backdrop layer behind floating glass controls, using a single rounded backdrop with a 65% surface tint (and a lighter tint over a dimmed background for menus). Keep the shadow outside the glass and avoid a second outline or inset fade. On web, use an approximately 82% tinted surface for controls and 90% for dense floating panels. Use approximately 18 units of backdrop blur. Use subtle refraction on Android where real backdrop sampling works, with a solid fallback for unsupported views, reduced transparency and battery saver. On web use backdrop blur and saturation with the same tint and rim. Keep inline list controls, segmented controls, forms, sheet headers and content, dialogs, booking references, and buttons inside floating glass cards solid opaque. Avoid overlapping glass layers.
- Prefer 160 to 220 ms transitions. Respect reduced motion, colour scheme and font scaling. Provide visible keyboard focus, accessible names, 48 unit hit areas and at least 4.5:1 contrast for body text. Use words and icons for status and errors.

## Shared flows

1. **Sign in** with a username and password. Android also asks for the server URL. Use a scenic photo and a compact sign-in form. Show connection failures separately from a wrong password.
2. **Trips** features the current or next trip. Separate upcoming and past trips. Use "New trip" for creation. For an empty account show "Where to next?" with one clear action. Never seed fake bookings or accounts.
3. **Itinerary** groups stops by local day. Use an add menu with Activity, Food & drink, Stay and Transportation, an ordered timeline, a compact date selector and plainly readable times, addresses and booking references. Put place lookup first when adding a visit and fill in a blank title from the chosen place. Expose editing, reordering and removal without requiring gestures. Confirm destructive actions. Keep drafts on failure.
4. On phones use one column, native back navigation and bottom sheets or full-screen forms. On wide screens use the available width for a trip list or day navigation beside details. Use inline feedback for offline, saving and conflict states.

On web, the logo links to My trips. The three-dot account menu offers Settings and Sign out. Use the full settings page for Account, Devices, Appearance, Maps & directions and Instance. Keep theme and Reduce transparency together in Appearance. Group the local map preview, expandable style controls and default directions app in Maps & directions.

## Android controls

Keep trip and stop editors in rounded sheets over the current screen. Pin Cancel and Save to the header and scroll the fields independently. Show external field labels, a light neutral fill and a clear focus border. Group the date, local start time and optional end time together. Offer keyboard entry alongside calendar and time wheel pickers.

Anchor stop actions to the three-dot button. Separate destructive actions with a divider, red text and an explicit confirmation that names the item. Use an opaque fallback when the backdrop is unavailable.

## Trip workspace

- Keep **Plan**, **Explore**, **Saved**, and **Bookings** visible in that order on both clients. The trip title opens details, including trip editing, notes, and Android's **Available offline** readiness. Keep **Back**, one members control, and **More** in the header. Keep the active date near the plan.
- Pair the map with **Plan**, **Explore**, and **Saved**. Give each pin and itinerary row a matching number and selected state. On desktop web Plan, float the trip header, section tabs and members in separate containers. Start the resizable itinerary below them and leave a small bottom inset. Keep search, map tools and the camera controls clear of the pane. Hide the map and its controls when the user closes it. On phones, use one **List / Map** switch with room to scroll above it. Preserve the active day, selection, filters, scroll position, and camera when switching views or editing.
- Show a summary of the destination, time zone, and dates during creation. Ask travelers to confirm the destination and time zone. Open undated trips in **Saved** so travelers can collect ideas and **Set dates** when ready. An itinerary visit requires a chosen day.
- Give **All days** the first position in the day selector. Avoid repeating a date beneath its selected tile. Keep travel totals by mode with the stop count and individual estimates between stops. Keep **Add stop** near the day it affects on desktop and beside the bottom switch on Android. Support place search, manual entry, and scheduling from a selected place. The stop menu provides Edit, Move to another day, Move up, Move down, and Delete. Expose keyboard alternatives to dragging. Show the local time, with the zone and day offset when relevant. On web, Ctrl+K or Command+K focuses map search. Arrow keys move between results, Enter selects, and Escape closes the list.
- **Explore** starts with a destination or the selected day. From Plan, allow a visit or a gap between visits to narrow the area. Keep the scope visible. Use compact rows with a reason, optional food tip and explicit save or scheduling actions. Distinguish straight-line distance from travel time. Keep dismissal reversible and personal. When discovery is unavailable, keep unplanned saved places accessible.
- **Explore gap** stays in Plan. Keep both timed visits visible around a temporary preview. On desktop, show up to three ideas inline and open more ideas beside the itinerary. On phones, use a draggable sheet with a pinned action and access to the map. Carry the selected place and editable visit duration between views. Keep the original route visible alongside the proposed detour. The free time already excludes the direct leg, so replace that leg with both proposed legs when estimating time left. Withhold an arrival or fit estimate if travel or timing is uncertain. Check the entire visit against known opening windows and count any wait before opening. Distinguish unknown hours from a closed venue. Only saving in the visit editor changes the itinerary.
- **Day planner** belongs in Plan. Offer a review when a visit conflicts with its neighbors or rain is forecast. Show current and proposed times, travel, affected visits and fixed bookings before applying an option. Let editors choose which timed visits can move. Keep completed and skipped visits visible. A delay changes the departure used to plan the rest of the day. Make it clear when a change only updates status and a conflict remains.
- Keep Bookings in one chronological feed. Show the outbound and return events of a shared confirmation as separate rows with local dates and times. Place the next relevant pass inline once, in its matching event. Open details in a web drawer or Android sheet. Offer **Mine** when assignments help distinguish the traveler's bookings. Use one **Add** action for **Reservation**, **Stay**, **Transportation**, and **File or link**. Make references copyable, identify ticket holders and recipients, and label issuer links and available offline originals.

- On web and Android, default to Porcelain with Pop icons and Balanced density. Keep the map independent of the app theme. Save the base map, icon style, density, place names and categories per device under Maps & directions on web and Map style on Android. Use a local Porto preview so opening Settings requires no external map requests. Limit street and place labels at low zoom. Show the provider path and inline travel estimates together. Leave gaps where routing is unavailable. Choose route and label colors for contrast with the map. Keep points of interest clickable. Preserve configured custom providers. Keep attribution visible and readable. Existing offline packs must still be usable.
- Use smaller, shared primitives for fields, menus, pills and segmented selection. External labels, rounded stroke icons and subtle press feedback define the Illuc appearance. Preserve platform text input, focus, insets, accessibility semantics and system back behavior so a future iOS client can follow the same patterns.

Check the same overnight trip in both clients. Test a long destination name, missing optional fields, empty days, a failed save, dark mode and a narrow phone. On Android verify saved data after a cold start in airplane mode.

### Map relief and discovery

The bundled OpenFreeMap style uses pale roads, green parks and blue water on Porcelain. The shared [landmark catalog](assets/ui/map-landmarks.json) defines a Midtown prototype. It stores original icon paths, label coordinates and tight building envelopes. From zoom 13 up to 14 the renderer uses original stepped silhouettes for five landmarks because overview tiles can omit buildings. At zoom 14 these give way to catalog-matched building parts with measured heights. Ordinary blocks remain flat until zoom 14.5 and reach their full height at 16.7. The two detailed extrusion layers use complementary filters and retain the provider's building heights, base heights and hidden-parent flags. Footprints with missing heights stay flat. Landmark labels are available even if a matching footprint is absent.

Balanced density starts with major hubs and geography before zoom 13, adds landmarks at 13, attractions at 15, and retail and dining at 17. Density and category settings control the decorative labels. Itinerary pins and temporary Explore results remain visible through those zoom changes. Cluster unplanned saves at wide zoom and keep selected saves individually tappable.

Map days can follow the editing day or use a comparison selection. Encode the day in the stop label during comparison and use a contrasting route casing. Offset routes by day so overlapping geometry stays readable. Automatic route requests process the focused day first, then other selected days. The clients retain compatible cached legs from older route records. Use Explore to find nearby places and clear temporary pins independently of Appearance.

The Midtown prototype keeps geometry and icons in the existing map renderer and works with cached vector tiles when those tiles are available. [Cesium OSM Buildings](https://cesium.com/platform/cesium-ion/content/cesium-osm-buildings/) provides global 3D Tiles derived from OpenStreetMap and requires attribution. [Cesium ion Self-Hosted](https://cesium.com/platform/cesium-ion/cesium-ion-self-hosted/) supports installation on a private or edge cluster under separate licensing. It would also require a compatible 3D Tiles renderer and a separate offline pipeline. Android would need profiling for decode time, GPU memory and interaction while routing overlays are visible. Keep the existing vector footprints for this prototype. The independent curated labels and original icons add no external requests or offline providers.

For review, open the default style and use **Midtown test camera** and **Midtown zoom in** in a development web build or under Android's debug **Tools** tab. Both controls use the same target, bearing, pitch and zoom values. Repeat in a city with few measured heights. Check 2D and 3D, light and dark, grayscale and a narrow screen, with two days sharing a route. On Android check frame pacing and cached tiles with connectivity disabled.


## Implementation references

Use the [web tokens](web/src/styles/tokens.css) and [Android theme](android/app/src/main/java/app/illuc/android/ui/theme/Theme.kt) to implement these roles. Keep the two palettes aligned. The [map appearance data](assets/ui/map-appearance.json) and [asset credits](assets/ui/PROVENANCE.md) apply to both clients.

The [Porto concepts and original review](docs/trip-planning/README.md) explain the design history. Use the guidelines above for current work.
