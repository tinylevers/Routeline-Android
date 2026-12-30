# Routeline (Android)

Native Android port (Kotlin + Jetpack Compose + MapLibre Native) of Routeline, a live Madison, WI (Metro Transit) bus map with offline vector basemap, all routes and stops, live arrivals, trip planner, route watch notifications, and timetables.

Workspace rules live in `~/Developer/AGENTS.md`; this file adds project-specific rules.

## Reference

- **Canonical iOS reference**: [tinylevers/Routeline](https://github.com/tinylevers/Routeline).
- **iOS Baseline**: `v1.0.0` (`main` at `0e4a434`, 2026-12; includes `CommuteWatch` / "My buses" commute notifications, `FeedSelection` + `TimetableIndex` / `LinkHealth` / `TimetableSwitch` multi-timetable auto-switching, `Settings > Timetables`, `Settings > About`, first-launch loading chip, location-off dialog, live bus age ticker, map-matched launch background, and large-text accessibility polish). Record any later iOS sync commit here and in `README.md`. The map's zoom and pan limit follows `74dfe65` (1.4.6, not yet released). Boarding rules, skipped stops and cancelled trips, the network view's route lines and the room around the map follow `08b473d` (1.4.11, not yet released). The extra rider information of 1.4.10 (stop marks, pick-up only stops, route notes) is left for the next sync.
- **Detailed port roadmap**: [`docs/android-port-spec.md`](docs/android-port-spec.md).

## Technical Context

- **Application ID / Namespace**: `dev.kosuke.routeline`
- **Licence**: GPL-3.0 (`Copyright (c) 2026 Kosuke Satake`). Keep the app free of proprietary Google Play Services SDKs (use standard Android `LocationManager`, `Geocoder`, `WorkManager`, and MapLibre Native Android).
- **Toolchain**: JDK 21, Gradle `9.1.0`, AGP `9.0.1`, Kotlin `2.3.20`, Compose BOM `2026.03.01`, `minSdk = 26`, `targetSdk = 36`, `compileSdk = 36`, `android` CLI.
- **Module architecture**:
  - `:core` — Pure Kotlin/JVM library (`kotlin("jvm")`, zero Android SDK dependencies) containing static GTFS parsing (using JVM `java.util.zip` — no third-party ZIP lib needed), `FeedSelection` & `TimetableIndex` / `LinkHealth` / `TimetableSwitch`, GTFS-Realtime protobuf decoding (`proto/gtfs-realtime.proto` via `protobuf-javalite`/`kotlin-lite`), injectable HTTP transport for `RealtimeClient`, `Geometry`, `RouteNetwork`, `RouteBundling` (`< 15,000` pieces per set), `Arrivals`, `BusNextTrip`, `ServiceStatus`, `ServiceOutlook`, `StopCodes`, `Watch` & `CommuteWatch`, `Planning` (`TripPlanner`, `Journey`, `MultiStop`), `Punctuality`, and `DataUsage`.
  - `:app` — Android Jetpack Compose + Material 3 + MapLibre Native Android (`org.maplibre.gl:android-sdk`), offline PMTiles basemap (`madison.pmtiles`, outside Git), Noto Sans glyphs, `basemap-light.json` / `basemap-dark.json`, live polling with `PublishLag` & "Save mobile data" controls, multi-timetable 3-slot management & auto-switching (`TimetablesScreen` + `TimetableChip`), bus dead-reckoning animation, stop/bus/trip/journey bottom sheets + dock chips, Service info board, Trip planner, `WorkManager` + foreground "My buses" commute notifications (`MyBusesScreen`), departure reminders as `AlarmManager` alarms, `About` screen with Privacy Policy & Support links, punctuality charts, adaptive phone/tablet layout (`>= 700dp` wide rail + panel without recreating MapView), and EN/JA in-app localization.
- **Data & Privacy constraints**:
  - Derived map/feed files (`data/`, `madison.pmtiles`, `mmt_gtfs.zip`, `punctuality.json`) stay outside Git (`.gitignore`). Never commit recordings or collector tokens.
  - Live vs scheduled times must always be clearly distinguished in UI. Live bus positions are never throttled by "Save mobile data".
  - Place search uses offline stops/saved places first and Android `Geocoder` (bounded to Madison, WI) for named places — never Apple Maps.

## Commands

- Core unit tests: `./gradlew :core:test`
- Full debug build: `./gradlew :app:assembleDebug`
- Lint: `./gradlew :app:lintDebug`
- Launch on emulator: `android emulator start medium_phone` then `android run`

## Definition of Done

- All `:core` domain, DST, protobuf, route bundling (`< 15,000` piece budget), and trip planner tests pass 100%.
- Offline map renders Madison routes, stops, and live buses smoothly without network tiles; offline and city-feed-error states are handled cleanly.
- UI verified in light/dark mode, English/Japanese, large text, and TalkBack on an Android emulator (and wide layout).
- Never commit local home-directory absolute paths, personal emails, `.label.toml`, `data/`, or build caches. Keep `push-guard` hook active.
