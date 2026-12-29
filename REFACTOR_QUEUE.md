# Illuc Refactor Queue (`refactor/overnight`)

Automated overnight refactoring queue for splitting monolithic files and migrating Web UI styles to Tailwind CSS v4.
Keep `main` untouched; land verified commits only on `refactor/overnight`.

## Rules for every worker
- Pure refactor only: preserve all public contracts, behavior, accessibility, light/dark themes, and domain invariants documented in `ARCHITECTURE.md` and `DESIGN.md`.
- Preserve existing comments and docstrings unrelated to moved/split code.
- Aim for cohesive modules (<350 lines per file where practical) with shallow nesting and zero duplicated logic.
- Web Tailwind migration: use `web/src/styles/tailwind.css` (`@theme inline` tokens from `tokens.css`). Preflight is intentionally disabled; do not break base resets, MapLibre styles, or complex keyframes. When moving rules from `bookings.css`, `index.css`, `app.css`, or `maps.css` to Tailwind utilities, remove unused legacy selectors once verified.
- Iterate and fix any compile, lint, or test errors during the refactor. Once your final verification run passes completely (and `git diff --check` is clean), commit all changes before replying.

---

## Web Track (verify: `(cd web && bun install --frozen-lockfile && bun run check && bun run test && bun run build)`)
- [ ] `W1` Split `web/src/components/trip/TripBookingsTab.tsx` (1,595 lines) into focused subcomponents and hooks, and migrate its styles from `web/src/components/trip/bookings.css` / `app.css` to Tailwind v4 utilities. Complete the full split and Tailwind migration of this target in one run. (`codex` / `gpt-6.2-sol`, `reasoningEffort: medium`)
- [ ] `W2` Split `web/src/components/StopFormModal.tsx` (1,993 lines) into focused form sections/hooks and migrate modal/form styles to Tailwind v4 utilities. Complete the full split and Tailwind migration of this target in one run. (`codex` / `gpt-6.2-sol`, `reasoningEffort: medium`)
- [ ] `W3` Split `web/src/views/TripDetailView.tsx` (1,621 lines) into header/tab/action subcomponents and migrate layout styles to Tailwind v4 utilities. Complete the full split and Tailwind migration of this target in one run. (`codex` / `gpt-6.2-sol`, `reasoningEffort: medium`)
- [ ] `W4` Split `web/src/components/trip/TripPlanWorkspace.tsx` (3,700 lines) into focused state hooks and presentational subcomponents, and migrate panel/itinerary styles from `app.css` / `index.css` / `maps.css` to Tailwind v4 utilities. (`codex` / `gpt-6.2-sol`, `reasoningEffort: medium`)
- [ ] `W5` Split `web/src/App.test.tsx` (2,355 lines) into feature-focused test suites and prune any remaining dead selectors from legacy CSS stylesheets. (`codex` / `gpt-6-luna`, `reasoningEffort: medium`)

## Android Track (verify: `(cd android && ./gradlew testDebugUnitTest lintDebug assembleDebug)`)
- [x] `A1` Split `android/app/src/main/java/app/illuc/android/ui/screens/PlanningEditors.kt` (1,982 lines) into focused editor composables/state helpers. (`codex` / `gpt-6.1-terra`, `reasoningEffort: medium`)
- [ ] `A2` Split `android/app/src/main/java/app/illuc/android/ui/maps/TripMapScreen.kt` (2,348 lines) into map canvas, overlays, bottom sheets, and state helpers. (`codex` / `gpt-6.1-terra`, `reasoningEffort: medium`)
- [ ] `A3` Refactor `android/app/src/main/java/app/illuc/android/ui/state/IllucViewModel.kt` (3,063 lines) by extracting cohesive feature state delegates/controllers while keeping `IllucViewModel` public API intact. (`codex` / `gpt-6.2-sol`, `reasoningEffort: medium`)
- [ ] `A4` Split `android/app/src/main/java/app/illuc/android/data/repository/IllucRepository.kt` (1,927 lines) into domain-focused repository collaborators (preserving Room sync, offline fallback, and revocation purge invariants). (`codex` / `gpt-6.1-terra`, `reasoningEffort: medium`)
- [ ] `A5` Split `android/app/src/main/java/app/illuc/android/data/api/IllucApiClient.kt` (1,450 lines) into endpoint-grouped HTTP helpers while preserving DTO compatibility. (`codex` / `gpt-6-luna`, `reasoningEffort: medium`)

## Backend Track (verify: `(cd backend && ./gradlew check installDist)`)
- [x] `B1` Split `backend/src/main/kotlin/app/illuc/backend/trips/TripService.kt` (1,600 lines) into cohesive domain services/helpers preserving route contracts and revision conflict behavior. (`codex` / `gpt-6.1-terra`, `reasoningEffort: medium`)
- [ ] `B2` Split `backend/src/main/kotlin/app/illuc/backend/trips/TripRepository.kt` (2,421 lines) into cohesive repository/DAO collaborators per aggregate while keeping transactional boundaries intact. (`codex` / `gpt-6.2-sol`, `reasoningEffort: medium`)
- [ ] `B3` Split `backend/src/test/kotlin/app/illuc/backend/IllucApiIntegrationTest.kt` (3,312 lines) into focused integration test classes with shared fixture helpers. (`codex` / `gpt-6-luna`, `reasoningEffort: medium`)
