# Routeline (Android)

A fast, live bus map for Madison, WI (Metro Transit) on Android (Kotlin + Jetpack Compose + MapLibre Native): see where the buses are on an offline map, check live arrivals alongside timetables, and plan trips with live delays.

> **Status: Feature-complete pre-release Android port (R1-0..R1-5 + UI/UX polish).** Ported from the canonical iOS app (`kosuke-apps/Routeline`).
>
> **iOS Baseline:** `v0.7.5` + pre-submission/GPL/stopped-bus commits through `0566604` (2026-11-22; includes `66d8e3e` weekday/weekend punctuality, `7a2fcec` stopped-bus dead-reckoning, and `a7f74a5` GPL-3.0). Unmerged iOS branch `feature/commute-notifications` (`c1b3a02`, `0.7.6` `CommuteWatch` / `MyBusesView`) is not yet included.

## Privacy

Routeline has no account, no analytics, no ads, and no server of its own. The map tiles live on-device; network requests go only to the City of Madison's public GTFS / GTFS-Realtime feeds (and optional system geocoder when searching for a place by name). See [`PRIVACY.md`](PRIVACY.md).

Routeline is an independent project. It is not made, endorsed, or supported by the City of Madison or Metro Transit.

## Build and test

Requires JDK 21 and the Android SDK (`ANDROID_HOME`).

```bash
./gradlew :core:test              # Pure Kotlin/JVM GTFS, planner, bundling & realtime tests
./gradlew :app:testDebugUnitTest  # Android app unit tests
./gradlew :app:assembleDebug      # Debug APK build
./gradlew :app:assembleRelease    # Minified R8 release APK build
./gradlew :app:lintDebug          # Android Lint verification
swift tools/make_icons.swift      # Regenerate adaptive & legacy launcher icons (macOS)
```

## Licence

GPL-3.0, Copyright (c) 2026 Kosuke Satake ([`LICENSE`](LICENSE)). Third-party libraries, map data attributions, and GTFS feed terms are documented in [`THIRD_PARTY.md`](THIRD_PARTY.md).

Built with AI assistance; design, review, and verification are by Kosuke Satake.
