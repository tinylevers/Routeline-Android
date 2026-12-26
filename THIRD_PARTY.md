# Third-party material

Routeline's own code is licensed under GPL-3.0 (`LICENSE`, Copyright (c) 2026 Kosuke Satake).

All libraries shipped in the app are recorded below with exact versions and licences, and credited inside Settings > Licences. No GPL-incompatible proprietary SDKs (such as Google Play Services) are required.

## Shipped dependencies, protocol schemas & map assets

| What | Coordinate / Path | Version | Where | Licence |
|---|---|---|---|---|
| GTFS-Realtime schema (`gtfs-realtime.proto`) | `proto/gtfs-realtime.proto` | 2.0 spec | `:core` | Apache License 2.0 (Copyright 2015 The GTFS Specifications Authors) |
| Protobuf Java Lite | `com.google.protobuf:protobuf-javalite` | `4.36.2` | `:core` (`api`) | BSD 3-Clause (`app/src/main/assets/licenses/protobuf.txt`) |
| Protobuf Kotlin Lite | `com.google.protobuf:protobuf-kotlin-lite` | `4.36.2` | `:core` (`api`) | BSD 3-Clause (`app/src/main/assets/licenses/protobuf.txt`) |
| Kotlin Standard Library | `org.jetbrains.kotlin:kotlin-stdlib` | `2.3.20` | `:core`, `:app` | Apache License 2.0 |
| Kotlinx Coroutines (`core`, `android`) | `org.jetbrains.kotlinx:kotlinx-coroutines-{core,android}` | `1.11.0` | `:core` (`api`), `:app` | Apache License 2.0 |
| Kotlinx Serialization (`core`, `json`) | `org.jetbrains.kotlinx:kotlinx-serialization-{core,json}` | `1.11.0` | `:core` (`api`) | Apache License 2.0 |
| AndroidX Core KTX | `androidx.core:core-ktx` | `1.18.0` | `:app` | Apache License 2.0 |
| AndroidX AppCompat (per-app locales) | `androidx.appcompat:appcompat` | `1.8.0` | `:app` | Apache License 2.0 |
| AndroidX Lifecycle (`runtime-ktx`, `runtime-compose`, `viewmodel-compose`) | `androidx.lifecycle:lifecycle-*` | `2.10.0` | `:app` | Apache License 2.0 |
| AndroidX Activity Compose | `androidx.activity:activity-compose` | `1.13.0` | `:app` | Apache License 2.0 |
| AndroidX WorkManager | `androidx.work:work-runtime-ktx` | `2.12.0` | `:app` | Apache License 2.0 |
| Jetpack Compose BOM | `androidx.compose:compose-bom` | `2026.03.01` | `:app` | Apache License 2.0 |
| Compose UI & Preview (`ui`, `ui-tooling-preview`) | `androidx.compose.ui:ui`, `androidx.compose.ui:ui-tooling-preview` | `1.10.6` (via BOM `2026.03.01`) | `:app` | Apache License 2.0 |
| Compose Material 3 | `androidx.compose.material3:material3` | `1.4.0` (via BOM `2026.03.01`) | `:app` | Apache License 2.0 |
| Compose Material Icons Extended | `androidx.compose.material:material-icons-extended` | `1.7.8` (via BOM `2026.03.01`) | `:app` | Apache License 2.0 |
| MapLibre Native Android | `org.maplibre.gl:android-sdk` | `13.7.1` | `:app` | BSD 2-Clause (`app/src/main/assets/licenses/maplibre-native.txt`) |
| MapLibre Java GeoJSON and Turf (transitive via MapLibre Native) | `org.maplibre.gl:android-sdk-{geojson,turf}` | `6.0.1` | `:app` | MIT in the repository (Copyright (c) 2018 Mapbox), Apache License 2.0 in the published POM (`app/src/main/assets/licenses/maplibre-java.txt`) |
| MapLibre Gestures (transitive via MapLibre Native) | `org.maplibre.gl:maplibre-android-gestures` | `0.0.4` | `:app` | BSD 2-Clause, with BSD and Apache-2.0 notices for code it includes (`app/src/main/assets/licenses/maplibre-gestures.txt`) |
| Gson (transitive via MapLibre Java) | `com.google.code.gson:gson` | `2.10.1` | `:app` | Apache License 2.0 |
| Timber (transitive via MapLibre Native) | `com.jakewharton.timber:timber` | `5.0.1` | `:app` | Apache License 2.0 |
| OkHttp | `com.squareup.okhttp3:okhttp-jvm` | `5.5.1` | `:app` | Apache License 2.0 (`app/src/main/assets/licenses/apache-2.0.txt`) |
| Okio (transitive via OkHttp) | `com.squareup.okio:okio` (`okio-jvm`) | `3.18.1` | `:app` | Apache License 2.0 (`app/src/main/assets/licenses/apache-2.0.txt`) |
| Guava ListenableFuture (transitive) | `com.google.guava:listenablefuture` | `1.0` | `:app` | Apache License 2.0 |
| JSpecify annotations (transitive) | `org.jspecify:jspecify` | `1.0.0` | `:app` | Apache License 2.0 |
| JetBrains annotations (transitive) | `org.jetbrains:annotations` | `23.0.0` | `:app` | Apache License 2.0 |
| Other AndroidX libraries (transitive) | `androidx.*` | As resolved by `./gradlew :app:dependencies --configuration releaseRuntimeClasspath` | `:app` | Apache License 2.0 |
| Noto Sans map label glyphs (`.pbf`) | `app/src/main/assets/glyphs/` | Bundled from `protomaps/basemaps-assets` | `:app` assets | SIL Open Font License 1.1 (`app/src/main/assets/glyphs/OFL.txt`) |
| Map styles (`basemap-light.json`, `basemap-dark.json`) | `app/src/main/assets/basemap-{light,dark}.json` | Generated from `@protomaps/basemaps` | `:app` assets | BSD 3-Clause / CC0 / MIT (`app/src/main/assets/licenses/protomaps-basemaps.txt`) |
| Offline map data (`madison.pmtiles`, outside Git) | Synced via `tools/sync_local_assets.sh` to `app/src/main/assets/maps/` | Derived from OpenStreetMap via Protomaps | `:app` local data | © OpenStreetMap contributors, ODbL 1.0 |
| Timetable & live feeds | City of Madison, WI, Metro Transit | Synced via `tools/sync_local_assets.sh` / live HTTPS | `:core`, `:app` | Feed `terms_of_use.txt` (summarised in [`docs/data-sources.md`](https://github.com/tinylevers/Routeline/blob/main/docs/data-sources.md)) |

## Used to build and test, not shipped

| What | Coordinate / Tool | Version | Where | Licence |
|---|---|---|---|---|
| Gradle Wrapper | `gradle-9.1.0-bin.zip` | `9.1.0` | Build system | Apache License 2.0 |
| Android Gradle Plugin | `com.android.application` | `9.0.1` | `:app` build | Apache License 2.0 |
| Kotlin Gradle & Compiler Plugins (`jvm`, `plugin.serialization`, `plugin.compose`) | `org.jetbrains.kotlin.*` | `2.3.20` | `:core`, `:app` build | Apache License 2.0 |
| Protobuf Gradle Plugin | `com.google.protobuf` | `0.10.1` | `:core` build | BSD 3-Clause |
| Protocol Buffers Compiler (`protoc`) | `com.google.protobuf:protoc` | `4.36.2` | `:core` codegen | BSD 3-Clause |
| JUnit Jupiter (JUnit 5) | `org.junit.jupiter:junit-jupiter` | `5.11.4` | `:core`, `:app` test | EPL-2.0 |
| JUnit Platform Launcher | `org.junit.platform:junit-platform-launcher` | `1.11.4` | `:core`, `:app` test runtime | EPL-2.0 |
| Kotlinx Coroutines Test | `org.jetbrains.kotlinx:kotlinx-coroutines-test` | `1.11.0` | `:core`, `:app` test | Apache License 2.0 |
| Compose UI Tooling (Debug only) | `androidx.compose.ui:ui-tooling` | `1.10.6` (via BOM `2026.03.01`) | `:app` `debugImplementation` | Apache License 2.0 |
