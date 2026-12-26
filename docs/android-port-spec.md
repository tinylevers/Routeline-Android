# Routeline Android Port Specification

This document defines the phased roadmap for porting iOS `Routeline` ([tinylevers/Routeline](https://github.com/tinylevers/Routeline)) to native Android (`Kotlin + Jetpack Compose + MapLibre Native`) inside `Routeline-Android`.

## Milestones

### R1-0: Project Skeleton & Protobuf Wiring
- Scaffold Gradle multi-module project matching `Mantissa-Android` toolchain (Gradle `9.1.0`, AGP `9.0.1`, Kotlin `2.3.20`, Compose BOM `2026.03.01`, `minSdk = 26`, `targetSdk = 36`, `compileSdk = 36`).
- `:core` (`kotlin("jvm")`, JUnit 5): wire `proto/gtfs-realtime.proto` code generation (`com.google.protobuf` plugin + `protobuf-javalite` / `protobuf-kotlin-lite`) and verify decoding a minimal `FeedMessage` in `:core:test`.
- `:app` (`com.android.application`, `applicationId = "dev.kosuke.routeline"`): depend on `:core`, configure EN/JA string resources (`values/strings.xml`, `values-ja/strings.xml`), and verify `./gradlew :app:assembleDebug`.
- Record exact Gradle dependency versions & licences in `THIRD_PARTY.md`.

### R1-1: Static GTFS, Realtime Decoding & Network Core (`:core`)
Port from [`Sources/RoutelineCore/`](https://github.com/tinylevers/Routeline/tree/main/Sources/RoutelineCore):
- `static/`: `CSV.kt`, `Models.kt` (`Route`, `Stop`, `Trip`, `StopTime`, `ServiceDate`, `Compass`), `Schedule.kt` (reads static GTFS zip via JVM `java.util.zip` or folder, service calendar with DST handling in `America/Chicago`, trips in progress)
- `realtime/`: `RealtimeModels.kt`, `RealtimeDecoder.kt`, `PublishLag.kt`, `RealtimeClient.kt` (injectable `HttpTransport` interface + `Date` header clock skew & response-byte transfer callback)
- `Geometry.kt` (haversine/planar distances, nearest point on polyline, bus-to-route deviation)
- `RouteNetwork.kt` (routes per stop, stops & headsign patterns per route/direction, terminal detection)
- **Acceptance Gate**: Ported unit test suites (`CSVTests`, `ScheduleTests`, `DaylightSavingTests`, `RealtimeDecoderTests`, `PublishLagTests`, `RealtimeClientTests`, `GeometryTests`, `RouteNetworkTests`) pass 100%.

### R1-2: Arrivals, Service Status, Watch & Punctuality (`:core`)
Port:
- `Arrivals.kt` (stop board with `unconfirmedGrace` 20 min, earlier/later windows, remaining stops of a trip)
- `BusNextTrip.kt` (layover / no-trip bus matching against trip updates)
- `ServiceStatus.kt` (per-route/per-bus delays, `FleetCounts`, cancelled trips, unpositioned trips)
- `ServiceOutlook.kt` (today's first/last and next trip)
- `StopCodes.kt` (extracting "Stop XXXX" from alert text)
- `Watch.kt` (`WatchEvaluator`, `WatchLedger`, per-route & per-destination late/early/alert rules)
- `punctuality/`: `ShapeIndex.kt`, `ArrivalEstimator.kt`, `PunctualityTable.kt`
- `DataUsage.kt` (per-kind Wi-Fi vs metered byte counter & polling interval policy)
- **Acceptance Gate**: Ported unit test suites (`ArrivalsTests`, `ServiceStatusTests`, `ServiceOutlookTests`, `StopCodesTests`, `WatchTests`, `PunctualityTests`) pass 100%.

### R1-3: Route Bundling & Trip Planner (`:core`)
Port:
- `RouteBundling.kt` (`RouteBundler.overview`, `simplified`, lane offsets, crowding, zoom-16 detail set, strict `< 15,000` pieces per set budget)
- `planning/`: `Journey.kt`, `TripPlanner.kt` (round-based connection scan with walking access/transfers and live delays), `MultiStop.kt` (up to 3 intermediate stops with stay times, depart-at / arrive-by)
- **Acceptance Gate**: Ported `RouteBundlingTests` (including piece-count budget assertion) and `TripPlannerTests` pass 100%.

### R1-4: Offline MapLibre Map, Live Polling & Core Sheets (`:app`)
Build native Android map & live core UI:
- MapLibre Native Android (`org.maplibre.gl:android-sdk`) hosted in a stable Compose wrapper (never recreated on sheet/panel/layout changes)
- Offline PMTiles basemap (`madison.pmtiles` loaded from app files/assets; verify `pmtiles://` support in MapLibre Android or local range-serving proxy if needed) + `basemap-light.json` / `basemap-dark.json` + Noto Sans glyphs
- Route lane layers, stop dots/arrows, live bus markers (route + pattern, direction ring, dashed ring for dead-reckoning `BusAnimator`, idle buses), focus & detour dashed styles
- Background coroutine polling loops (fast vehicle loop using `PublishLag` + watchdog; separate slow loop for alerts & trip predictions; "Save mobile data" & `DataMeter`)
- Stop sheet (live vs scheduled, earlier/later departures, full timetable), Bus sheet (remaining stops), Trip sheet, and bottom-right Dock chips
- **Acceptance Gate**: Renders offline map + live or fixture buses cleanly on `medium_phone` AVD without crashes; map layers & taps verified via `android screen` / `android layout`.

### R1-5: Service Board, Trip Planner UI, Watch Notifications, Wide Layout & Polish (`:app`)
- Navigation drawer (phone) & persistent wide rail + side panel (`>= 700dp` tablet/landscape)
- Service info board (alerts, fleet delays, favourites summary)
- Trip planner UI (stops, saved places, recent/saved trips, map long-press pin, Android `Geocoder` place search bounded to Madison, multi-stop editor, journey overlay)
- Punctuality detail charts (Compose Canvas)
- Local route watch (`WorkManager` periodic check + `NotificationCompat` with drawn route-badge icon) and trip departure reminders
- Settings (theme, refresh, mobile data, language switcher EN/JA, credits & licences screen)
- TalkBack accessibility audit & EN/JA localization parity
- **Acceptance Gate**: Full AVD verification (`medium_phone` + tablet width, light/dark, EN/JA, offline/error states).
