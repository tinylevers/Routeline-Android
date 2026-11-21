# Third-party material

Routeline's own code is licensed under GPL-3.0 (`LICENSE`, Copyright (c) 2026 Kosuke Satake).

All libraries shipped in the app will be recorded below with exact versions and licences, and credited inside Settings > Licences. No GPL-incompatible proprietary SDKs (such as Google Play Services) are required.

## Shipped dependencies & protocol schemas

| What | Coordinate / Path | Version | Where | Licence |
|---|---|---|---|---|
| GTFS-Realtime schema (`gtfs-realtime.proto`) | `proto/gtfs-realtime.proto` | 2.0 spec | `:core` | Apache License 2.0 (Copyright 2015 The GTFS Specifications Authors) |
| Protobuf Java Lite | `com.google.protobuf:protobuf-javalite` | `4.36.2` | `:core` (`api`) | BSD 3-Clause |
| Protobuf Kotlin Lite | `com.google.protobuf:protobuf-kotlin-lite` | `4.36.2` | `:core` (`api`) | BSD 3-Clause |
| Kotlin Standard Library | `org.jetbrains.kotlin:kotlin-stdlib` | `2.3.20` | `:core`, `:app` | Apache License 2.0 |
| Kotlinx Coroutines Core | `org.jetbrains.kotlinx:kotlinx-coroutines-core` | `1.11.0` | `:core` (`api`) | Apache License 2.0 |
| Kotlinx Serialization JSON | `org.jetbrains.kotlinx:kotlinx-serialization-json` | `1.11.0` | `:core` (`api`) | Apache License 2.0 |
| AndroidX Core KTX | `androidx.core:core-ktx` | `1.18.0` | `:app` | Apache License 2.0 |
| AndroidX Lifecycle Runtime KTX | `androidx.lifecycle:lifecycle-runtime-ktx` | `2.10.0` | `:app` | Apache License 2.0 |
| AndroidX Activity Compose | `androidx.activity:activity-compose` | `1.13.0` | `:app` | Apache License 2.0 |
| Jetpack Compose BOM | `androidx.compose:compose-bom` | `2026.03.01` | `:app` | Apache License 2.0 |
| Compose UI & Preview (`ui`, `ui-tooling-preview`) | `androidx.compose.ui:ui`, `androidx.compose.ui:ui-tooling-preview` | `1.10.6` (via BOM `2026.03.01`) | `:app` | Apache License 2.0 |
| Compose Material 3 | `androidx.compose.material3:material3` | `1.4.0` (via BOM `2026.03.01`) | `:app` | Apache License 2.0 |

## Planned dependencies & data assets (upcoming milestones)

| What | Coordinate / Source | Target Milestone | Licence |
|---|---|---|---|
| MapLibre Native Android | `org.maplibre.gl:android-sdk` | R1-4 (`:app`) | BSD 2-Clause |
| OkHttp | `com.squareup.okhttp3:okhttp` | R1-4 (`:app`) | Apache License 2.0 |
| AndroidX WorkManager | `androidx.work:work-runtime-ktx` | R1-5 (`:app`) | Apache License 2.0 |
| Noto Sans map label glyphs (`.pbf`) | Bundled from `protomaps/basemaps-assets` | R1-4 (`:app` assets) | SIL Open Font License 1.1 |
| Map styles (`basemap-light.json`, `basemap-dark.json`) | Generated from `@protomaps/basemaps` | R1-4 (`:app` assets) | BSD 3-Clause / CC0 / MIT |
| Offline map data (`madison.pmtiles`, outside Git) | Derived from OpenStreetMap via Protomaps | R1-4 (device data) | © OpenStreetMap contributors, ODbL 1.0 |
| Timetable & live feeds | City of Madison, WI, Metro Transit | R1-1 / R1-4 | Feed `terms_of_use.txt` (summarised in `../../iOS/Headway/docs/data-sources.md`) |

## Used to build and test, not shipped

| What | Coordinate / Tool | Version | Where | Licence |
|---|---|---|---|---|
| Gradle Wrapper | `gradle-9.1.0-bin.zip` | `9.1.0` | Build system | Apache License 2.0 |
| Android Gradle Plugin | `com.android.application` | `9.0.1` | `:app` build | Apache License 2.0 |
| Kotlin Gradle & Compiler Plugins (`jvm`, `plugin.serialization`, `plugin.compose`) | `org.jetbrains.kotlin.*` | `2.3.20` | `:core`, `:app` build | Apache License 2.0 |
| Protobuf Gradle Plugin | `com.google.protobuf` | `0.10.1` | `:core` build | BSD 3-Clause |
| Protocol Buffers Compiler (`protoc`) | `com.google.protobuf:protoc` | `4.36.2` | `:core` codegen | BSD 3-Clause |
| JUnit Jupiter (JUnit 5) | `org.junit.jupiter:junit-jupiter` | `5.11.4` | `:core` test | EPL-2.0 |
| JUnit Platform Launcher | `org.junit.platform:junit-platform-launcher` | `1.11.4` | `:core` test runtime | EPL-2.0 |
| Kotlinx Coroutines Test | `org.jetbrains.kotlinx:kotlinx-coroutines-test` | `1.11.0` | `:core` test | Apache License 2.0 |
| Compose UI Tooling (Debug only) | `androidx.compose.ui:ui-tooling` | `1.10.6` (via BOM `2026.03.01`) | `:app` `debugImplementation` | Apache License 2.0 |
