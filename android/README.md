# Illuc Android

Native Kotlin + Jetpack Compose + Room Android client for Illuc.

## Requirements

- **JDK**: **Java 21** (used in GitHub Actions CI, verified with Eclipse Temurin 21; also builds on newer JDKs such as JDK 25 via Android Studio JBR).
- **Android SDK** (`ANDROID_HOME` pointing to your SDK root, e.g. `$HOME/Android/Sdk`):
  - Platform: `platforms;android-37.0` (`compileSdk = 37`, `targetSdk = 37`, `minSdk = 26`)
  - Build Tools: `build-tools;36.0.0` (pinned in `app/build.gradle.kts` and matches AGP `9.5.3` `DEFAULT_BUILD_TOOLS_REVISION`)
  - Platform Tools (for `adb` / emulator verification): `platform-tools`
- **Gradle**: Included standalone Gradle wrapper (`./gradlew`, Gradle 9.9.4).

### CI `sdkmanager` Packages

GitHub Actions `ubuntu-latest` runners do not preinstall Android 17 (`android-37.0`) or Build Tools `36.0.0` by default. Install the exact packages before running Gradle:

```bash
yes | sdkmanager --licenses
sdkmanager "platforms;android-37.0" "build-tools;36.0.0"
```

## Build and Verify

Run from `android/`:

```bash
./gradlew testDebugUnitTest lintDebug assembleDebug
```

If local disk space under `$HOME` is tight, point Gradle's cache to a temporary tmpfs directory:

```bash
GRADLE_USER_HOME=/tmp/illuc-android-gradle ./gradlew testDebugUnitTest lintDebug assembleDebug
```

Debug APK output: `app/build/outputs/apk/debug/app-debug.apk`.

## Transport Security & Local Developer Testing

- **Release / normal installs require HTTPS**:
  - `app/src/main/res/xml/network_security_config.xml` sets `<base-config cleartextTrafficPermitted="false">` with system trust anchors only.
  - `ServerUrlNormalizer` always defaults schemeless server URLs to `https://` and rejects `http://` when `BuildConfig.DEBUG` is `false`.
  - `IllucApiClient` disables HTTPS-to-HTTP redirects (`followSslRedirects(false)`) and refuses disallowed `http://` requests before transmitting credentials or bearer tokens.
- **Debug-only local loopback / emulator exceptions**:
  - `app/src/debug/res/xml/network_security_config.xml` and debug URL validation allow explicit `http://` **only** for `localhost`, `127.0.0.1`, `[::1]`, and the Android emulator host loopback `10.0.2.2` (for example `http://10.0.2.2:8080`).
  - Schemeless input (such as `10.0.2.2:8080` or `localhost:8080`) still defaults to `https://` to prevent accidental plaintext credential submission, and `http://` to remote or LAN hosts is rejected in all build types.

## Assets

Visual assets are generated locally from the shared repository SVGs so the app never fetches remote imagery:

- `../assets/icon.svg` -> `app/src/main/res/drawable/ic_illuc_logo.xml` and adaptive launcher vector layers (`app/src/main/res/mipmap-anydpi/ic_launcher.xml` with foreground, background, and monochrome vector drawables; no legacy raster mipmap PNGs are needed with `minSdk = 26`).
- `../assets/coast.svg` -> `app/src/main/res/drawable-nodpi/illuc_coast.png` (rendered locally via `rsvg-convert -w 1600 -h 880`).

## Architecture Highlights

- **Configurable server URL & Auth**: Validates and normalizes `https://` server URLs (with explicit debug-only loopback/emulator `http://` exceptions), probes `/api/v1/info` to distinguish connection failures from wrong passwords, and stores the revocable bearer session encrypted at rest via Android Keystore (`AES/GCM/NoPadding`).
- **Offline-first Room Cache & Isolation**: Every cached table (`trips`, `stops`, `bookings`, `sync_metadata`) is scoped by a cryptographic `namespaceKey` (`SHA-256(serverUrl + "\n" + sessionId)`). Snapshots are written atomically inside Room transactions, cold starts in airplane mode read directly from Room with an explicit last refresh timestamp, failed refreshes preserve the previous saved copy, and sign-out or `401` session revocation immediately wipes the encrypted session and local database cache.
- **Travel Semantics & Conflict Drafts**: Itinerary days and stop start/end moments preserve local dates, 24-hour times, and IANA time zones independent of the phone's time zone. Optimistic concurrency conflicts (`409 stale_revision`) preserve unsaved trip and stop drafts so the user can reload the latest revision and re-save or switch to the server copy.
