package dev.kosuke.routeline.support

import dev.kosuke.routeline.core.Route
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Palette mode controlling how transit route polylines and badges are colored. */
@Serializable
enum class RoutePalette {
    @SerialName("agency")
    AGENCY,

    @SerialName("distinct")
    DISTINCT,

    @SerialName("quiet")
    QUIET,
}

/** Map surface colors for light and dark basemap themes (packed ARGB [Int]). */
data class MapTheme(
    val isDark: Boolean,
    val routeCasing: Int,
    val stopFill: Int,
    val stopStroke: Int,
    val labelText: Int,
    val labelHalo: Int,
) {
    companion object {
        val LIGHT = MapTheme(
            isDark = false,
            routeCasing = 0xFFFFFFFF.toInt(),
            stopFill = 0xFFFFFFFF.toInt(),
            stopStroke = 0xFF334155.toInt(),
            labelText = 0xFF1E293B.toInt(),
            labelHalo = 0xFFFFFFFF.toInt(),
        )

        val DARK = MapTheme(
            isDark = true,
            routeCasing = 0xFF1F1F1F.toInt(),
            stopFill = 0xFF1E293B.toInt(),
            stopStroke = 0xFFE2E8F0.toInt(),
            labelText = 0xFFE2E8F0.toInt(),
            labelHalo = 0xFF1F1F1F.toInt(),
        )

        fun forMode(isDark: Boolean): MapTheme = if (isDark) DARK else LIGHT
    }
}

/**
 * Pure Kotlin ARGB color utilities for route fills, dark-map contrast lifting, and text legibility.
 * Avoids `android.graphics.Color` so JVM unit tests run without Android framework stubs.
 */
object RouteColors {
    const val WHITE: Int = 0xFFFFFFFF.toInt()
    const val BLACK: Int = 0xFF111827.toInt()
    const val QUIET_HEX: String = "8E8E93"
    const val DEFAULT_HEX: String = "5A6B7B"

    private const val MIN_DARK_MAP_LUMINANCE = 0.38
    private const val LIGHT_TEXT_LUMINANCE_THRESHOLD = 0.62

    private val DISTINCT_HEX = listOf(
        "E69F00",
        "56B4E9",
        "009E73",
        "F0E442",
        "0072B2",
        "D55E00",
        "CC79A7",
        "332288",
        "88CCEE",
        "44AA99",
        "117733",
        "999933",
        "DDCC77",
        "CC6677",
        "882255",
        "AA4499",
    )

    /** Parses a 6-digit (`RRGGBB`) or 8-digit (`AARRGGBB`) hex string into a packed ARGB [Int]. */
    fun parseHex(hex: String): Int {
        val cleaned = hex.trim().removePrefix("#")
        return when (cleaned.length) {
            6 -> {
                val rgb = cleaned.toLongOrNull(16) ?: 0x5A6B7BL
                (0xFF000000L or rgb).toInt()
            }
            8 -> {
                val argb = cleaned.toLongOrNull(16) ?: 0xFF5A6B7BL
                argb.toInt()
            }
            else -> 0xFF5A6B7B.toInt()
        }
    }

    /** Formats the RGB channels of [color] as an uppercase 6-character hex string without `#`. */
    fun toHex(color: Int): String = String.format(
        Locale.US,
        "%02X%02X%02X",
        (color ushr 16) and 0xFF,
        (color ushr 8) and 0xFF,
        color and 0xFF,
    )

    /** Formats the RGB channels of [color] as a `#RRGGBB` string for MapLibre style properties. */
    fun toCssHex(color: Int): String = "#${toHex(color)}"

    fun red(color: Int): Double = ((color ushr 16) and 0xFF) / 255.0

    fun green(color: Int): Double = ((color ushr 8) and 0xFF) / 255.0

    fun blue(color: Int): Double = (color and 0xFF) / 255.0

    fun rgb(red: Double, green: Double, blue: Double, alpha: Double = 1.0): Int {
        val a = (alpha.coerceIn(0.0, 1.0) * 255.0).roundToInt().coerceIn(0, 255)
        val r = (red.coerceIn(0.0, 1.0) * 255.0).roundToInt().coerceIn(0, 255)
        val g = (green.coerceIn(0.0, 1.0) * 255.0).roundToInt().coerceIn(0, 255)
        val b = (blue.coerceIn(0.0, 1.0) * 255.0).roundToInt().coerceIn(0, 255)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    /** Rec. 601 perceived luminance in `[0.0, 1.0]`. */
    fun perceivedLuminance(color: Int): Double =
        0.299 * red(color) + 0.587 * green(color) + 0.114 * blue(color)

    /** Lifts very dark route colors so they remain legible against the dark basemap. */
    fun forDarkMap(color: Int): Int {
        val lum = perceivedLuminance(color)
        if (lum >= MIN_DARK_MAP_LUMINANCE) return color
        val lift = ((MIN_DARK_MAP_LUMINANCE - lum) / (1.0 - lum)).coerceIn(0.0, 0.70)
        val r = red(color)
        val g = green(color)
        val b = blue(color)
        return rgb(
            red = r + (1.0 - r) * lift,
            green = g + (1.0 - g) * lift,
            blue = b + (1.0 - b) * lift,
        )
    }

    /** Chooses high-contrast white or dark text for a badge filled with [backgroundColor]. */
    fun textOn(backgroundColor: Int): Int =
        if (perceivedLuminance(backgroundColor) > LIGHT_TEXT_LUMINANCE_THRESHOLD) BLACK else WHITE

    /** Returns the 6-digit hex fill string for [route] under [palette]. */
    fun fillHex(route: Route, palette: RoutePalette, among: List<Route> = emptyList()): String =
        fillHex(
            routeId = route.id,
            agencyColorHex = route.colorHex,
            palette = palette,
            orderedRouteIds = among.map { it.id },
        )

    /** Returns the packed ARGB [Int] fill color for [route] under [palette]. */
    fun fill(route: Route, palette: RoutePalette, among: List<Route> = emptyList()): Int =
        parseHex(fillHex(route, palette, among))

    /** Returns the 6-digit hex fill string for [routeId] and [agencyColorHex] under [palette]. */
    fun fillHex(
        routeId: String,
        agencyColorHex: String,
        palette: RoutePalette,
        orderedRouteIds: List<String> = emptyList(),
    ): String = when (palette) {
        RoutePalette.QUIET -> QUIET_HEX
        RoutePalette.AGENCY -> agencyColorHex.trim().removePrefix("#").uppercase(Locale.US).ifEmpty { DEFAULT_HEX }
        RoutePalette.DISTINCT -> {
            val idx = orderedRouteIds.indexOf(routeId).takeIf { it >= 0 } ?: abs(routeId.hashCode())
            DISTINCT_HEX[idx % DISTINCT_HEX.size]
        }
    }
}
