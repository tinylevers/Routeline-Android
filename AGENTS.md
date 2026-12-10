# Routeline (Android)

Native Android port (Kotlin + Jetpack Compose + MapLibre Native) of Routeline, a live Madison, WI (Metro Transit) bus map with offline vector basemap, all routes and stops, live arrivals, trip planner, route watch notifications, and timetables.

Workspace rules live in `~/Developer/AGENTS.md`; this file adds project-specific rules.

## Reference & Coordination

- **Canonical iOS reference**: `../../iOS/Routeline/` (label `K-0048`; read-only — never edit files in the iOS repository).
- **iOS Baseline**: `v1.0.0` (`main` at `0e4a434`, 2026-12; includes `CommuteWatch` / "My buses" commute notifications, `FeedSelection` + `TimetableIndex` / `LinkHealth` / `TimetableSwitch` multi-timetable auto-switching, `Settings > Timetables`, `Settings > About`, first-launch loading chip, location-off dialog, live bus age ticker, map-matched launch background, and large-text accessibility polish). Record any later iOS sync commit here and in `README.md`.
- **Planning & Coordinator thread**: Antigravity conversation `e8f50de9-37d9-4831-8a0a-5358b1a32472`. Report milestone completion, blockers, or architectural changes back to the coordinator thread.
- **Detailed port roadmap**: [`docs/android-port-spec.md`](docs/android-port-spec.md).

## Technical Context

- **Application ID / Namespace**: `dev.kosuke.routeline`
- **Licence**: GPL-3.0 (`Copyright (c) 2026 Kosuke Satake`). Keep the app free of proprietary Google Play Services SDKs (use standard Android `LocationManager`, `Geocoder`, `WorkManager`, and MapLibre Native Android).
- **Toolchain**: Align with `Mantissa-Android` — JDK 21, Gradle `9.1.0`, AGP `9.0.1`, Kotlin `2.3.20`, Compose BOM `2026.03.01`, `minSdk = 26`, `targetSdk = 36`, `compileSdk = 36`, `android` CLI (`~/.local/bin/android`), AVD `medium_phone`.
- **Module architecture**:
  - `:core` — Pure Kotlin/JVM library (`kotlin("jvm")`, zero Android SDK dependencies) containing static GTFS parsing (using JVM `java.util.zip` — no third-party ZIP lib needed), `FeedSelection` & `TimetableIndex` / `LinkHealth` / `TimetableSwitch`, GTFS-Realtime protobuf decoding (`proto/gtfs-realtime.proto` via `protobuf-javalite`/`kotlin-lite`), injectable HTTP transport for `RealtimeClient`, `Geometry`, `RouteNetwork`, `RouteBundling` (`< 15,000` pieces per set), `Arrivals`, `BusNextTrip`, `ServiceStatus`, `ServiceOutlook`, `StopCodes`, `Watch` & `CommuteWatch`, `Planning` (`TripPlanner`, `Journey`, `MultiStop`), `Punctuality`, and `DataUsage`.
  - `:app` — Android Jetpack Compose + Material 3 + MapLibre Native Android (`org.maplibre.gl:android-sdk`), offline PMTiles basemap (`madison.pmtiles`, outside Git), Noto Sans glyphs, `basemap-light.json` / `basemap-dark.json`, live polling with `PublishLag` & "Save mobile data" controls, multi-timetable 3-slot management & auto-switching (`TimetablesScreen` + `TimetableChip`), bus dead-reckoning animation, stop/bus/trip/journey bottom sheets + dock chips, Service info board, Trip planner, `WorkManager` + foreground "My buses" commute notifications (`MyBusesScreen`), `About` screen with Privacy Policy & Support links, punctuality charts, adaptive phone/tablet layout (`>= 700dp` wide rail + panel without recreating MapView), and EN/JA in-app localization.
- **Data & Privacy constraints**:
  - Derived map/feed files (`data/`, `madison.pmtiles`, `mmt_gtfs.zip`, `punctuality.json`) stay outside Git (`.gitignore`). Never commit recordings or collector tokens.
  - Live vs scheduled times must always be clearly distinguished in UI. Live bus positions are never throttled by "Save mobile data".
  - Place search uses offline stops/saved places first and Android `Geocoder` (bounded to Madison, WI) for named places — never Apple Maps.

## Verification & Harness Policy

- Run implementation tasks inside `closed-loop-harness` (`~/Developer/Projects/Software/ai-tools/agy-harness/agy_harness.py` with `--auto-mode` and `--parent-id` session isolation) using the model policy in `models_config.json`.
- Protect test suites with `--protect` during harness runs so workers cannot weaken assertions.
- UI & map verification uses `compose-preview` and `android-device-hub` / `android layout` / `android screen` on `medium_phone`.

## Commands

- Core unit tests: `./gradlew :core:test`
- Full debug build: `./gradlew :app:assembleDebug`
- Lint: `./gradlew :app:lintDebug`
- Launch on emulator: `android emulator start medium_phone` then `android run`

## Definition of Done

- All `:core` domain, DST, protobuf, route bundling (`< 15,000` piece budget), and trip planner tests pass 100%.
- Offline map renders Madison routes, stops, and live buses smoothly without network tiles; offline and city-feed-error states are handled cleanly.
- UI verified in light/dark mode, English/Japanese, large text, and TalkBack on `medium_phone` (and wide layout).
- Never commit local home-directory absolute paths, personal emails, `.label.toml`, `data/`, or build caches. Keep `push-guard` hook active.
