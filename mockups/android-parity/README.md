# Illuc on Android

- [Interactive Liquid Glass options (3 UI/UX sets, Light + Dark)](options.html) - compares three distinct Android Liquid Glass directions side-by-side and in 2-up deep dives across all 10 screens.
- [Original flat baseline study](index.html) - the initial non-glass structural comparison from the first review pass.

## Three Liquid Glass UI/UX options

All three options keep Illuc's `com.kyant.backdrop` Liquid Glass controls (floating frosted capsules, specular rims, glass photo pills, glass context menus, and the Reduce transparency solid fallback) while bringing full parity with Web (5 trip sections in Web order, colored Map POIs, 6 base maps + 5 icon packs + density/labels/categories, and a dedicated iOS-style Settings page).

| Option | Trip navigation | Map & POIs workflow | iOS-style Settings | Best fit |
| --- | --- | --- | --- | --- |
| **1. Glass Dock** | Floating 5-tab Liquid Glass bottom capsule (`Itinerary`, `Saved`, `Transports`, `Bookings`, `Details`). | Centered floating Liquid Glass `Map` / `List` pill above the dock; full-screen map with floating glass place card. | Classic iOS inset grouped rows with colorful rounded-square icon tiles and live summary values. | Closest evolution of current Android's Liquid Glass bar, with clutter and overlap removed. |
| **2. Map-First Sheet** | Detached iOS 26 split dock: compact 5-tab Liquid Glass capsule + circular `+` action orb. | Map stays live above Itinerary and Saved places in a 3-detent draggable sheet (`Map`, `Split`, `List`). | Frosted glass header, monochrome icon tiles, and an inline 3-swatch Map appearance strip. | Map-heavy planners who want Web's split map + itinerary feel on a phone. |
| **3. Web Tabs + Lens** | Horizontally scrollable Web-parity top pill tabs with item counts (`Saved places 4`, `Transports 2`, `Bookings 3`). | Compact centered bottom Liquid Glass `[ List | Map ]` lens + circular `+` orb; maximum screen height for maps and editorial stop cards. | Searchable iOS grouped Settings with a dual App Theme + Map Style visual preview card and inline Reduce transparency switch. | Maximum viewport height, exact Web top-tab layout, zero 5-tab bottom bar crowding. |

## What makes the trip feel crowded

Android gives the traveler two ways to navigate the same trip. The bottom bar contains Map. Inside Map, a second set of panels contains Itinerary, Explore, Saved places and Routes. Itinerary also has its own day selector and stop list outside the map. A traveler looking for a saved café must first know to open Map. A traveler wanting to edit the trip must guess that More means Details.

The [web trip sections](../../web/src/views/TripDetailView.tsx) give a more predictable answer. Use the same five destinations in the same order. Make Map a view of the current list. Keep the date, selected item, filters and scroll position when switching views. Back closes a place, then returns to its list, then returns to My trips. On wide screens, place the map beside that same list.

The review follows [Android trip selection](../../android/app/src/main/java/app/illuc/android/ui/state/IllucViewModel.kt) into the [active workspace](../../android/app/src/main/java/app/illuc/android/ui/maps/TripMapScreen.kt). The separate TripDetailScreen is not the normal phone entry point. This study predates the [current design system](../../DESIGN.md).

## Where the clients differ

| Area | Finding | Proposed Android behavior |
| --- | --- | --- |
| Itinerary | Share sits beside the day. Add stop floats above the bottom bar and can cover a stop. The same list appears in the map sheet. | Put Add stop beside the date. Give sharing one consistent location in the trip header. Reserve space for navigation. Keep the row menu for editing and accessible reordering. |
| Saved places | Android already saves places and routes. The [web workspace](../../web/src/components/trip/TripPlanWorkspace.tsx) also exposes saved search and planning filters. | Use Saved in the bar and Saved places as the full title. Offer All, Unplanned and In itinerary. Show saved routes below places. Keep route planning with the day's stops. |
| Map points of interest | [Native hit testing](../../android/app/src/main/java/app/illuc/android/ui/maps/NativeTripMap.kt) only finds rendered symbols. The [bundled light style](../../assets/ui/map-index-light.json) starts ordinary ranked POI labels at zoom 16 or 17. [Web styling](../../web/src/lib/mapStyle.ts) starts ordinary icons at 13 with Balanced density. A city view can therefore look empty on Android. | Show category icons at the web thresholds. Prioritize numbered stops and keep attribution visible. Tapping a place opens a short sheet with Save and Add to day. Keep Explore, manual pins and fit-to-route available from contextual map controls. |
| Map appearance | Android chooses the bundled light or dark style from the app theme. Web has [independent preferences](../../web/src/lib/mapAppearance.ts). | Open the same Map appearance page from Settings and the map layers button. Default to Porcelain, Pop and Balanced. Store preferences per device. Respect custom providers and existing offline packs. |
| Transports and Bookings | Both already exist. Android puts Bookings first, labels the other tab Transport and separates each reference from its copy action. | Follow web order. Pair local departure and arrival times, show next-day and zone changes when relevant, and link to the matching booking. Keep Copy beside the reference. |
| Trip details | More contains trip information while an overflow menu also offers trip management. | Name the tab Details. Put editing, membership, notes, offline availability and confirmed deletion here. Preserve viewer and owner permissions. |
| Settings | The [Android account sheet](https://github.com/bpcosta1/illuc/blob/80aeb753c5abf161c7ed3e03ec7c4267efdf8d13/android/app/src/main/java/app/illuc/android/ui/screens/AccountSheet.kt) mixes identity, theme, transparency, sessions and sign-out. [Web Settings](../../web/src/views/SettingsView.tsx) separates Account, Devices, Appearance and Instance. | Open a full page from the gear on My trips. Use inset groups, current values and drill-down rows. Retain Reduce transparency and offline maps. Add profile editing, password changes and role-gated [users and invitations](../../web/src/components/AdminSettings.tsx). Confirm local data removal on sign-out. |

## Recommended sequence

1. Unify the trip sections and list state. Verify that opening a stop, switching to its map pin and returning leaves the same day and row in view. Keep All days available for longer trips.
2. Promote Saved places and expose POIs. Verify that adding a saved place moves it from Unplanned to In itinerary, while saving alone leaves the day unchanged.
3. Ship Settings and map appearance together. Verify independent app and map themes, then reopen in airplane mode with an existing offline pack. Keep cached itinerary and booking references available when the map cannot load.

## Scope

These are light-mode design studies using local Illuc assets and fictional trip data. The map uses a static Porto preview with illustrative pins. Search, filters and changes operate on sample data. Secondary forms and account actions are sketches. No server, routing, authentication, persistence or offline behavior is simulated. Findings come from source and repository captures, not a live device session.

[Android itinerary capture](../liquid-glass/android-comparison/navigation-light.png) · [Android map capture](../liquid-glass/android-comparison/navigation-map.png) · [Web workspace capture](../implementation/porto-plan.png). The web capture predates the Saved places tab. Current source determines the comparison.
