# Routeline (Android)

A fast, live bus map for Madison, WI (Metro Transit) on Android (Kotlin + Jetpack Compose + MapLibre Native): see where the buses are on an offline map, check live arrivals alongside timetables, and plan trips with live delays.

> **Status:** ported from the iOS app (`tinylevers/Routeline`, v1.0.0). Checked on an Android emulator; not yet tried on a physical phone.
>
> **iOS Baseline:** `v1.0.0` (`main` at `0e4a434`, 2026-12; includes "My buses" commute notifications, multi-timetable auto-switching and `Settings > Timetables`, `Settings > About` with Privacy Policy & Support links, first-launch loading chip, location-off dialog, live bus GPS age ticker, map-matched launch background, and large-text accessibility polish). The map's zoom and pan limit follows `74dfe65` (1.4.6, not yet released). Boarding rules, skipped stops and cancelled trips, the network view's route lines and the room around the map follow `08b473d` (1.4.11, not yet released). The extra rider information of 1.4.10 (stop marks, pick-up only stops, route notes) is left for the next sync.

## Install

Routeline is not on an app store: the APK is attached to each [release](https://github.com/tinylevers/Routeline-Android/releases/latest). It needs Android 8.0 or later. It has been checked on an Android emulator, not yet on a physical phone.

1. From the [latest release](https://github.com/tinylevers/Routeline-Android/releases/latest), download `Routeline-<version>.apk` (about 81 MB).
2. To check that the file is the published one, download `Routeline-<version>.apk.sha256` into the same folder and, on a computer, run `shasum -a 256 -c Routeline-<version>.apk.sha256`. It prints `OK`.
3. Open the APK on the phone. The first time, Android says that for your security the phone isn't allowed to install unknown apps from this source: choose **Settings**, allow it for the app you opened the file with, and go back.
4. To update, download the newer APK and open it. It installs over the old one and keeps your settings, saved places and My buses.

## Compared with the iOS app

The screens, wording and behaviour follow the iOS app. Both apps read the same map, timetable, map style and punctuality files, and save settings, My buses rules, saved places and the data meter in the same JSON shape under the same names. Neither app can export them yet, so nothing moves from one phone to the other by itself.

Where this app differs, and why:

| Difference | Why |
|---|---|
| The system back gesture closes a sheet or goes back one step | Android navigation |
| Sheets have a button that shrinks them to a dock at the foot of the map | The sheets are not iOS sheets with drag detents |
| Favourites use a star button, and lists are reordered and trimmed from a menu | Used in place of iOS swipe actions and edit mode |
| A journey opens in a half-height sheet over the map | The map stays in view |
| A minute in the full timetable opens that trip | Addition |
| Place names are looked up with the phone's geocoder, which needs a connection | No Apple Maps |
| Departure reminders are Android alarms, and My buses notices are checked by WorkManager | Android decides when background work runs |
| Settings are backed up by Android backup | No iCloud |
| Installed from an APK | No App Store |

## Privacy

Routeline has no account, no analytics, no ads, and no server of its own. The map tiles live on-device; network requests go only to the City of Madison's public GTFS / GTFS-Realtime feeds (and optional system geocoder when searching for a place by name). See [`PRIVACY.md`](PRIVACY.md).

Routeline is an independent project. It is not made, endorsed, or supported by the City of Madison or Metro Transit.

## Build and test

Requires JDK 21 and the Android SDK (`ANDROID_HOME`).

A fresh clone does not include the offline basemap tiles (`madison.pmtiles`), seed timetable (`mmt_gtfs.zip`), or punctuality statistics (`punctuality.json`) — these derived files are excluded from Git. Without them the app still builds and runs, falling back to a plain map style and downloading the timetable from Madison Metro on first launch.

To bundle the offline Madison basemap (OpenStreetMap data via Protomaps, requires the `pmtiles` CLI) and optional seed timetable before building, replace `<YYYYMMDD>` with the date of a recent daily build from https://maps.protomaps.com/builds/ (older builds are removed):

```bash
mkdir -p app/src/main/assets/maps app/src/main/assets/seed
pmtiles extract "https://build.protomaps.com/<YYYYMMDD>.pmtiles" \
  app/src/main/assets/maps/madison.pmtiles \
  --bbox="-89.62,42.93,-89.20,43.20" --maxzoom=15
curl -fsSL "https://transitdata.cityofmadison.com/GTFS/mmt_gtfs.zip" \
  -o app/src/main/assets/seed/mmt_gtfs.zip
```

The punctuality statistics (`punctuality.json`) are made from recordings of the live feeds and cannot be downloaded; a build without them shows none. How the released APK is built is in [`docs/release.md`](docs/release.md).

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
