# Android work

- Trace state through [UI state](app/src/main/java/app/illuc/android/ui/state), [repository](app/src/main/java/app/illuc/android/data/repository) and [local storage](app/src/main/java/app/illuc/android/data/local). Check [Android DTOs](app/src/main/java/app/illuc/android/data/api/ApiDtos.kt) against OpenAPI when the server changes.
- For Room changes, review the [exported schemas](app/schemas) and test upgrades. For sync changes, verify a failed refresh, account switch, revocation and offline restart. Check that private ticket files follow access changes. Keep [debug networking](README.md#development-connections) separate from release behavior.
- For UI changes, check system back, insets, font scaling and light and dark themes. Respect [offline map limits](MAPS.md#offline-basemaps). Run the [Android checks](../CONTRIBUTING.md#build-and-test) and describe any device behavior left unverified.
