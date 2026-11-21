# Third-party material

Routeline's own code is licensed under GPL-3.0 (`LICENSE`, Copyright (c) 2026 Kosuke Satake).

All libraries shipped in the app will be recorded below with exact versions and licences, and credited inside Settings > Licences. No GPL-incompatible proprietary SDKs (such as Google Play Services) are required.

## Planned / Shipped dependencies & assets

| What | Where | Licence |
|---|---|---|
| `gtfs-realtime.proto` | `proto/gtfs-realtime.proto` | Apache License 2.0 (Copyright 2015 The GTFS Specifications Authors) |
| Protobuf Java/Kotlin Lite (`com.google.protobuf`) | `:core` Gradle dependency | BSD 3-Clause |
| MapLibre Native Android (`org.maplibre.gl:android-sdk`) | `:app` Gradle dependency | BSD 2-Clause |
| AndroidX, Jetpack Compose, Material 3, WorkManager, OkHttp | `:app` Gradle dependencies | Apache License 2.0 |
| Noto Sans map label glyphs (`.pbf`) | Bundled from `protomaps/basemaps-assets` | SIL Open Font License 1.1 |
| Map styles (`basemap-light.json`, `basemap-dark.json`) | Generated from `@protomaps/basemaps` | BSD 3-Clause / CC0 / MIT |
| Offline map data (`madison.pmtiles`, outside Git) | Derived from OpenStreetMap via Protomaps | © OpenStreetMap contributors, ODbL 1.0 |
| Timetable & live feeds | City of Madison, WI, Metro Transit | Feed `terms_of_use.txt` (summarised in `../../iOS/Headway/docs/data-sources.md`) |

## Used to build and test, not shipped

| What | Where | Licence |
|---|---|---|
| JUnit 5 / Kotlin Test | `:core` and `:app` test targets | EPL-2.0 / Apache-2.0 |
