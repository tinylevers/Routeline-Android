package dev.kosuke.routeline.support

import androidx.annotation.StringRes
import dev.kosuke.routeline.R

/** Bundled software or data license entry viewable inside Credits & Licences. */
data class LicenseEntry(
    val id: String,
    val name: String,
    @StringRes val purpose: Int,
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
            purpose = R.string.licence_purpose_routeline,
            licence = "GNU General Public License v3.0",
            copyright = "Copyright (c) 2026 Kosuke Satake",
            assetPath = "licenses/gpl-3.0.txt",
        ),
        LicenseEntry(
            id = "maplibre-native",
            name = "MapLibre Native Android",
            purpose = R.string.licence_purpose_maplibre_native,
            licence = "BSD 2-Clause License",
            copyright = "Copyright (c) 2021 MapLibre contributors",
            assetPath = "licenses/maplibre-native.txt",
        ),
        LicenseEntry(
            id = "maplibre-java",
            name = "MapLibre Java (GeoJSON & Turf)",
            purpose = R.string.licence_purpose_maplibre_java,
            licence = "MIT License / Apache License 2.0",
            copyright = "Copyright (c) 2018 Mapbox",
            assetPath = "licenses/maplibre-java.txt",
        ),
        LicenseEntry(
            id = "maplibre-gestures",
            name = "MapLibre Gestures for Android",
            purpose = R.string.licence_purpose_maplibre_gestures,
            licence = "BSD 2-Clause License",
            copyright = "Copyright (c) 2018 Mapbox, 2024 MapLibre contributors",
            assetPath = "licenses/maplibre-gestures.txt",
        ),
        LicenseEntry(
            id = "gson",
            name = "Gson",
            purpose = R.string.licence_purpose_gson,
            licence = "Apache License 2.0",
            copyright = "Copyright 2008 Google Inc.",
            assetPath = "licenses/apache-2.0.txt",
        ),
        LicenseEntry(
            id = "timber",
            name = "Timber",
            purpose = R.string.licence_purpose_timber,
            licence = "Apache License 2.0",
            copyright = "Copyright 2013 Jake Wharton",
            assetPath = "licenses/apache-2.0.txt",
        ),
        LicenseEntry(
            id = "kotlin",
            name = "Kotlin Standard Library & kotlinx",
            purpose = R.string.licence_purpose_kotlin,
            licence = "Apache License 2.0",
            copyright = "Copyright JetBrains s.r.o. and Kotlin contributors",
            assetPath = "licenses/apache-2.0.txt",
        ),
        LicenseEntry(
            id = "annotations",
            name = "JSpecify, JetBrains Annotations & ListenableFuture",
            purpose = R.string.licence_purpose_annotations,
            licence = "Apache License 2.0",
            copyright = "Copyright The JSpecify Authors, JetBrains s.r.o., The Guava Authors",
            assetPath = "licenses/apache-2.0.txt",
        ),
        LicenseEntry(
            id = "protobuf",
            name = "Protocol Buffers (Java/Kotlin Lite)",
            purpose = R.string.licence_purpose_protobuf,
            licence = "BSD 3-Clause License",
            copyright = "Copyright 2008 Google Inc.",
            assetPath = "licenses/protobuf.txt",
        ),
        LicenseEntry(
            id = "gtfs-realtime",
            name = "GTFS Realtime Specification",
            purpose = R.string.licence_purpose_gtfs_realtime,
            licence = "Apache License 2.0",
            copyright = "Copyright 2015 The GTFS Specifications Authors",
            assetPath = "licenses/apache-2.0.txt",
        ),
        LicenseEntry(
            id = "okhttp",
            name = "OkHttp",
            purpose = R.string.licence_purpose_okhttp,
            licence = "Apache License 2.0",
            copyright = "Copyright 2019 Square, Inc.",
            assetPath = "licenses/apache-2.0.txt",
        ),
        LicenseEntry(
            id = "okio",
            name = "Okio",
            purpose = R.string.licence_purpose_okio,
            licence = "Apache License 2.0",
            copyright = "Copyright 2013 Square, Inc.",
            assetPath = "licenses/apache-2.0.txt",
        ),
        LicenseEntry(
            id = "androidx-compose",
            name = "AndroidX, WorkManager & Jetpack Compose",
            purpose = R.string.licence_purpose_androidx_compose,
            licence = "Apache License 2.0",
            copyright = "Copyright The Android Open Source Project",
            assetPath = "licenses/apache-2.0.txt",
        ),
        LicenseEntry(
            id = "noto-sans",
            name = "Noto Sans",
            purpose = R.string.licence_purpose_noto_sans,
            licence = "SIL Open Font License 1.1",
            copyright = "Copyright 2022 The Noto Project Authors",
            assetPath = "glyphs/OFL.txt",
        ),
        LicenseEntry(
            id = "protomaps-basemaps",
            name = "Protomaps Basemaps",
            purpose = R.string.licence_purpose_protomaps_basemaps,
            licence = "BSD 3-Clause / CC0 / MIT",
            copyright = "Copyright 2019-2023 Protomaps LLC",
            assetPath = "licenses/protomaps-basemaps.txt",
        ),
    )
}
