# Building the release APK

The APK on the releases page is the release build of a tagged commit plus three data files that are not in Git. From the
same commit, the same three files and the same toolchain, the build gives a byte-identical unsigned APK.

## Data files

| File in the data folder | What it is | Where it comes from | Without it |
|---|---|---|---|
| `maps/madison.pmtiles` | Offline map (about 17 MB) | `pmtiles extract`, see [README](../README.md#build-and-test). Daily Protomaps builds are removed after a while, so keep the file that shipped | Plain map, no streets |
| `seed/mmt_gtfs.zip` | Timetable for the first launch (about 8 MB) | The city's feed, see [README](../README.md#build-and-test). Take the current one before a release and check `feed_info.txt` for its dates | Downloaded on first launch |
| `punctuality/punctuality.json` | How punctual routes and stops have been (about 2 MB) | Made from the author's recordings of the live feeds with the tools of the iOS repository. It cannot be downloaded | No punctuality statistics |

With all three the unsigned APK is about 81 MB, without them about 55 MB. Both contain native code for `arm64-v8a`,
`armeabi-v7a`, `x86` and `x86_64`.

## Steps

Requires JDK 21 and the Android SDK (`ANDROID_HOME`) with platform 36 and build tools 36.1.0.

```bash
git clone https://github.com/tinylevers/Routeline-Android.git
cd Routeline-Android
git checkout v<version>
tools/sync_local_assets.sh <data folder>
./gradlew :core:test :app:testDebugUnitTest :app:assembleRelease :app:lintDebug
```

The script must say it copied all three files. Build from a clean checkout of the tag: the APK records the commit.

Align and sign with the release key, which is kept outside the repository. Every release has to be signed with the same
key, or it cannot be installed over the previous one. `apksigner` asks for the password.

```bash
BUILD_TOOLS="$ANDROID_HOME/build-tools/36.1.0"
"$BUILD_TOOLS/zipalign" -P 16 -f 4 app/build/outputs/apk/release/app-release-unsigned.apk aligned.apk
"$BUILD_TOOLS/apksigner" sign --ks <release keystore> --ks-key-alias <alias> --out Routeline-<version>.apk aligned.apk
"$BUILD_TOOLS/apksigner" verify --print-certs Routeline-<version>.apk
shasum -a 256 Routeline-<version>.apk > Routeline-<version>.apk.sha256
```

Attach `Routeline-<version>.apk` and `Routeline-<version>.apk.sha256` to the release, and put the SHA-256 in the
release notes.

## Data notices

The map is © OpenStreetMap contributors (ODbL 1.0). The timetable and the statistics made from the city's feeds are
used under the City of Madison's terms, which allow redistribution for helping transit riders; the terms are in
`terms_of_use.txt` inside the timetable archive. The app shows both credits in the navigation menu, in Settings and in
Settings > About. See [`THIRD_PARTY.md`](../THIRD_PARTY.md).
