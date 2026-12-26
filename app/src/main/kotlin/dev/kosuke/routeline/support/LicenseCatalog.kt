package dev.kosuke.routeline.support

/** Bundled software or data license entry viewable inside Credits & Licences. */
data class LicenseEntry(
    val id: String,
    val name: String,
    val purpose: String,
    val licence: String,
    val copyright: String,
    val assetPath: String,
)

/** Catalog of all third-party libraries, schemas, fonts, and Routeline's own GPL-3.0 notice. */
object LicenseCatalog {
    val entries: List<LicenseEntry> = listOf(
        LicenseEntry(
            id = "routeline",
            name = "Routeline",
            purpose = "Madison live bus map, timetable, and trip planner",
            licence = "GNU General Public License v3.0",
            copyright = "Copyright (c) 2026 Kosuke Satake",
            assetPath = "licenses/gpl-3.0.txt",
        ),
        LicenseEntry(
            id = "maplibre-native",
            name = "MapLibre Native Android",
            purpose = "Offline vector & PMTiles map rendering engine",
            licence = "BSD 2-Clause License",
            copyright = "Copyright (c) 2021 MapLibre contributors",
            assetPath = "licenses/maplibre-native.txt",
        ),
        LicenseEntry(
            id = "protobuf",
            name = "Protocol Buffers (Java/Kotlin Lite)",
            purpose = "Binary GTFS-Realtime feed decoding",
            licence = "BSD 3-Clause / Apache License 2.0",
            copyright = "Copyright 2008 Google Inc.",
            assetPath = "licenses/apache-2.0.txt",
        ),
        LicenseEntry(
            id = "gtfs-realtime",
            name = "GTFS Realtime Specification",
            purpose = "Transit vehicle positions, trip updates, and alerts schema",
            licence = "Apache License 2.0",
            copyright = "Copyright 2015 The GTFS Specifications Authors",
            assetPath = "licenses/apache-2.0.txt",
        ),
        LicenseEntry(
            id = "okhttp",
            name = "OkHttp",
            purpose = "HTTPS transit feed client and conditional timetable updates",
            licence = "Apache License 2.0",
            copyright = "Copyright 2019 Square, Inc.",
            assetPath = "licenses/apache-2.0.txt",
        ),
        LicenseEntry(
            id = "okio",
            name = "Okio",
            purpose = "Buffered I/O layer used by OkHttp",
            licence = "Apache License 2.0",
            copyright = "Copyright 2013 Square, Inc.",
            assetPath = "licenses/apache-2.0.txt",
        ),
        LicenseEntry(
            id = "androidx-compose",
            name = "AndroidX, WorkManager & Jetpack Compose",
            purpose = "Adaptive Material 3 UI, background route watch, and per-app locales",
            licence = "Apache License 2.0",
            copyright = "Copyright The Android Open Source Project",
            assetPath = "licenses/apache-2.0.txt",
        ),
        LicenseEntry(
            id = "noto-sans",
            name = "Noto Sans",
            purpose = "Offline map label glyph fonts",
            licence = "SIL Open Font License 1.1",
            copyright = "Copyright 2022 The Noto Project Authors",
            assetPath = "glyphs/OFL.txt",
        ),
        LicenseEntry(
            id = "protomaps-basemaps",
            name = "Protomaps Basemaps",
            purpose = "Light & dark map style specifications and PMTiles schema",
            licence = "BSD 3-Clause / CC0 / MIT",
            copyright = "Copyright 2019-2023 Protomaps LLC",
            assetPath = "licenses/protomaps-basemaps.txt",
        ),
    )
}
