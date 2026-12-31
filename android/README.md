# Illuc Android

Native Kotlin + Jetpack Compose + Room Android client for Illuc.

## Install or update

Download `illuc-android.apk` from [GitHub Releases](https://github.com/bpcosta1/illuc/releases/latest) and open it on your phone. Android may ask you to allow installs from your browser or file manager. Enter your self-hosted HTTPS URL and sign in. Future APKs signed with the same Illuc release key install over this one.

If Android reports a signing conflict with a locally built APK, confirm your trip edits have synced before uninstalling that build. Uninstalling clears cached trip data and tickets. Install the GitHub APK and sign in again to sync from your server.

Check **Trip details** (tap the trip title or open **Trip details** from the three-dot menu) -> **Available offline** before departure to see separate readiness for your synced itinerary, authorized pass files, and downloaded map coverage, along with the last successful refresh and retry actions for pending or failed items. External issuer links, new place searches, uncached routes, and trip edits require a connection. You can reclaim downloaded map areas or local pass copies from **Available offline** without deleting trip data. See [trip maps and offline downloads](MAPS.md).

## Navigate a trip

Open a trip card to reach **Plan**, **Explore**, **Saved**, and **Bookings** from the top tabs. Tap the trip title for details or the member avatars for sharing. Undated trips open in **Saved** with a **Set dates** action so you can collect ideas before scheduling days.

Open **Explore** to find ideas for the destination or a day. It loads only when opened and shows ranked saved places, highlights, local food, nearby ideas, and hidden gems with reasons, map pins, hours, and source credits. Switch between destination and day scope, then filter by food, sights, outdoors, indoor, free, or dismissed ideas. Use **Explore nearby** on a Plan stop to narrow the results to that part of the trip. Hide or restore ideas for your account from any member role. If the server is older, offline, or a provider fails, Explore keeps unplanned saved places accessible. See [trip recommendations](../backend/maps-contract.md#trip-recommendations) for how suggestions work.

Tap **Explore gap** between timed stops to open suggestions within **Plan**. Filter by **All**, **Food**, **Sights**, or **Saved**, and select an idea to see a temporary visit between the stops. Drag the sheet handle up for more ideas or down to return to the itinerary. Use the map button to compare the proposed walking route with the original route. Change the visit length on the preview in 15-minute steps. The preview accounts for both walks, the full visit and any wait for opening. It blocks additions that exceed the available time or fall outside known opening hours. If hours or travel estimates are unavailable, check the timing yourself in the editor. **Add** opens the stop editor with the place, day, and visit duration filled in. The itinerary changes when you save the stop.

Choose a date in **Plan** to see its title, stop count, weather pill (when enabled on your server), and travel totals by mode. Tap a day's weather pill or stop weather badge for hourly details, seasonal averages on distant dates, and attribution. **All days** shows the itinerary in collapsible day sections. Tap a travel estimate between stops for mode, duration, and directions options. In **Plan** and **Saved**, switch between **List** and **Map** at the bottom. Wide screens show both together. Editors can use the round action beside the switch to add a stop or save a place, or open **Add** in **Bookings** for a reservation, stay, transportation, or file or link. See [trip maps and offline downloads](MAPS.md) for map controls and search.

### Plan and adjust a day

In **Plan**, tap **Optimize day**. When the schedule conflicts or the hourly forecast includes rain, look for **Review schedule fixes** or **Plan around the rain** in the same place. Check the visit times that can move. Untimed visits are flexible by default. Bookings stay fixed. For a rainy day, **Find indoor alternatives** opens **Explore** with the day and indoor filter selected.

Tap a stop or open its three-dot menu and choose **Update progress**. Choose **Done**, **Delayed** or **Skip**. For timed visits that finish the same day, **Delayed** lets you set the new local departure and choose which remaining times can move. **Mark as planned** resets a previous update. Skipped stops remain in the list and the route bypasses them.

Tap **Preview changes** to compare the proposed order, times and travel with the current plan. Check any warnings and select a proposal. **Apply changes** updates the shared trip. Previews require editor access and a connection, and expire after 15 minutes. If another member edits the trip, refresh and preview again. The last synced progress remains available offline.

### Manage visits and bookings

**Activity** and **Food & drink** add visits to a day. **Stay** records a property and its dates, with optional times and a tentative status. Its property is the default starting point from the morning after check-in through checkout day. Use **Day options → Set day origin** to choose a starting point or **Change** beside an existing origin. Use **Directions to stop 1** to open navigation. **Transportation** groups one or more reserved segments, each with its own local dates, optional times and time zones. Journeys added from **Bookings** start with **Show on itinerary** off.

A connected refresh caches stays, journeys, day origins and booking links for offline reading. Ticket originals still follow the ticket's access and offline download settings.

From My trips, open **Settings** to search preferences, review your profile, or manage devices and server information. Open the **Appearance** preview tile to choose an app theme, reduce transparency, or pick temperature units (`Auto`, `Celsius`, or `Fahrenheit`). The **Map style** preview tile opens the independent map preferences. **Travel & maps** groups travel estimates and your downloaded areas.

Select a Bookings event to open its details. The next relevant pass appears inside its event. The [Bookings actions](app/src/main/java/app/illuc/android/ui/screens/BookingsTimeline.kt) use the existing booking editor for stays and transportation until [#3](https://github.com/bpcosta1/illuc/issues/3) supplies their dedicated editors and segment records.

## Requirements

Use the [project JDK](../CONTRIBUTING.md#build-and-test) and set `ANDROID_HOME` to the Android SDK root. Install the command-line tools and platform tools. The [SDK setup script](../scripts/setup-android-sdk.sh) lists the platform and build tools required by [the app](app/build.gradle.kts). CI runs the script and accepts SDK licenses for missing packages.

## Build and verify

Run the [Android checks](../CONTRIBUTING.md#build-and-test). The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk` under this directory. Set `GRADLE_USER_HOME` to relocate the Gradle cache if space is tight.

Gradle reads `versionName` from the repository [VERSION](../VERSION) file maintained by Release Please. It derives `versionCode` in SemVer order so backports cannot accidentally supersede newer versions. Minor and patch numbers each support 0 through 999. Each version reserves slots for `alpha.1` through `alpha.15`, then `beta.1` through `beta.15`, then `rc.1` through `rc.15`, followed by the stable APK. The build rejects unsupported versions and codes above Android's 2,100,000,000 limit.

See [CI and releases](../docs/ci-cd.md) for signing and publishing.

## Development connections

Release builds require HTTPS. A missing scheme defaults to HTTPS in every build. For an emulator talking to the development host, use an explicit `http://10.0.2.2:8080` in a debug build. Check the [URL validator](app/src/main/java/app/illuc/android/data/api/ServerUrlNormalizer.kt) and [debug network policy](app/src/debug/res/xml/network_security_config.xml) for the actual allowlist. Keep the [release policy](app/src/main/res/xml/network_security_config.xml) strict.

## Shared resources

The [app build](app/build.gradle.kts) packages shared typography, map styles, previews and selected trip covers. See [asset provenance](../assets/ui/PROVENANCE.md) and the [design system](../DESIGN.md). Update the launcher vectors and in-app drawable together if [the icon](../assets/icon.svg) changes.
