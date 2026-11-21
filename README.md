# Routeline (Android)

A fast, live bus map for Madison, WI (Metro Transit) on Android (Kotlin + Jetpack Compose + MapLibre Native): see where the buses are on an offline map, check live arrivals alongside timetables, and plan trips with live delays.

> **Status: In development.** Porting the engine and UI from the iOS app (`kosuke-apps/Routeline`) to native Android.

## Privacy

Routeline has no account, no analytics, no ads, and no server of its own. The map tiles live on-device; network requests go only to the City of Madison's public GTFS / GTFS-Realtime feeds (and optional system geocoder when searching for a place by name). See [`PRIVACY.md`](PRIVACY.md).

Routeline is an independent project. It is not made, endorsed, or supported by the City of Madison or Metro Transit.

## Build and test

Requires JDK 21 and the Android SDK (`ANDROID_HOME`).

```bash
./gradlew :core:test          # Pure Kotlin/JVM GTFS, planner, bundling & realtime tests
./gradlew :app:assembleDebug  # Debug APK build
```

## Licence

GPL-3.0, Copyright (c) 2026 Kosuke Satake ([`LICENSE`](LICENSE)). Third-party libraries, map data attributions, and GTFS feed terms are documented in [`THIRD_PARTY.md`](THIRD_PARTY.md).

Built with AI assistance; design, review, and verification are by Kosuke Satake.
