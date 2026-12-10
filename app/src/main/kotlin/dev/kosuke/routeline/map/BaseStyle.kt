package dev.kosuke.routeline.map

import android.content.Context
import android.content.res.AssetManager
import java.io.File

/**
 * Prepares offline MapLibre style JSON in `context.filesDir/basemap/`, extracting
 * `madison.pmtiles` and Noto Sans PBF glyphs from assets on demand and rewriting
 * `__PMTILES__` and `__GLYPHS__` placeholders to `file://` URLs.
 */
object BaseStyle {
    private const val ASSET_PMTILES = "maps/madison.pmtiles"
    private const val ASSET_GLYPHS_DIR = "glyphs"
    private const val ASSET_STYLE_LIGHT = "basemap-light.json"
    private const val ASSET_STYLE_DARK = "basemap-dark.json"

    data class PreparedStyle(
        val isDark: Boolean,
        val hasVectorTiles: Boolean,
        val styleJson: String,
        val styleFile: File,
    ) {
        val styleUri: String
            get() = "file://${styleFile.absolutePath}"
    }

    @Synchronized
    fun prepare(context: Context, isDark: Boolean): PreparedStyle {
        val assets = context.assets
        val baseDir = File(context.filesDir, "basemap").apply { mkdirs() }
        val pmtilesFile = File(baseDir, "madison.pmtiles")
        val glyphsDir = File(baseDir, "glyphs").apply { mkdirs() }

        val hasPmtiles = copyPmtilesIfNeeded(assets, pmtilesFile)
        val glyphsMarker = File(glyphsDir, ".extracted_v1")
        if (!glyphsMarker.isFile) {
            copyGlyphsIfNeeded(assets, ASSET_GLYPHS_DIR, glyphsDir)
            runCatching { glyphsMarker.writeText("ok") }
        }

        val styleJson = if (hasPmtiles) {
            val assetName = if (isDark) ASSET_STYLE_DARK else ASSET_STYLE_LIGHT
            val template = try {
                assets.open(assetName).bufferedReader(Charsets.UTF_8).use { it.readText() }
            } catch (_: Exception) {
                null
            }
            if (template != null) {
                template
                    .replace("__PMTILES__", "file://${pmtilesFile.absolutePath}")
                    .replace("__GLYPHS__", "file://${glyphsDir.absolutePath}")
            } else {
                plainStyle(isDark = isDark, glyphsDir = glyphsDir)
            }
        } else {
            plainStyle(isDark = isDark, glyphsDir = glyphsDir)
        }

        val styleFile = File(baseDir, if (isDark) "style-dark.json" else "style-light.json")
        try {
            styleFile.writeText(styleJson, Charsets.UTF_8)
        } catch (_: Exception) {
            // Non-fatal; callers can also pass styleJson directly to Style.Builder().fromJson().
        }

        return PreparedStyle(
            isDark = isDark,
            hasVectorTiles = hasPmtiles,
            styleJson = styleJson,
            styleFile = styleFile,
        )
    }

    fun plainStyle(isDark: Boolean, glyphsDir: File? = null): String {
        val bg = if (isDark) "#1f1f1f" else "#f8fafc"
        val glyphsField = if (glyphsDir != null) {
            """"glyphs":"file://${glyphsDir.absolutePath}/{fontstack}/{range}.pbf","""
        } else {
            ""
        }
        return """{"version":8,"name":"Routeline plain",$glyphsField"sources":{},"layers":[{"id":"background","type":"background","paint":{"background-color":"$bg"}}]}"""
    }

    private fun copyPmtilesIfNeeded(assets: AssetManager, dest: File): Boolean {
        val assetSize = try {
            assets.openFd(ASSET_PMTILES).use { it.length }
        } catch (_: Exception) {
            try {
                assets.open(ASSET_PMTILES).use { stream ->
                    val buf = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val read = stream.read(buf)
                        if (read <= 0) break
                        total += read
                    }
                    total
                }
            } catch (_: Exception) {
                return dest.isFile && dest.length() > 0L
            }
        }

        if (dest.isFile && dest.length() == assetSize && assetSize > 0L) {
            return true
        }

        return try {
            val tmp = File(dest.parentFile, "${dest.name}.tmp")
            assets.open(ASSET_PMTILES).use { input ->
                tmp.outputStream().buffered().use { output ->
                    input.copyTo(output, bufferSize = 128 * 1024)
                }
            }
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
            dest.isFile && dest.length() > 0L
        } catch (_: Exception) {
            dest.isFile && dest.length() > 0L
        }
    }

    private fun copyGlyphsIfNeeded(assets: AssetManager, assetPath: String, destDir: File) {
        val entries = try {
            assets.list(assetPath)
        } catch (_: Exception) {
            null
        } ?: return

        for (entry in entries) {
            val childAssetPath = "$assetPath/$entry"
            val childDest = File(destDir, entry)
            val isKnownFile = entry.endsWith(".pbf", ignoreCase = true) ||
                entry.endsWith(".txt", ignoreCase = true) ||
                entry.endsWith(".json", ignoreCase = true)
            val subEntries = if (isKnownFile) {
                null
            } else {
                try {
                    assets.list(childAssetPath)
                } catch (_: Exception) {
                    null
                }
            }
            if (!subEntries.isNullOrEmpty()) {
                childDest.mkdirs()
                copyGlyphsIfNeeded(assets, childAssetPath, childDest)
            } else {
                if (childDest.isFile && childDest.length() > 0L) continue
                try {
                    childDest.parentFile?.mkdirs()
                    assets.open(childAssetPath).use { input ->
                        childDest.outputStream().buffered().use { output ->
                            input.copyTo(output)
                        }
                    }
                } catch (_: Exception) {
                    // Ignore non-file or unreadable asset entry.
                }
            }
        }
    }
}
