package dev.kosuke.routeline.map

import dev.kosuke.routeline.core.Coordinate
import kotlin.math.cos

/** Edge insets in density-independent pixels (points) for fitting map bounds around overlays. */
data class EdgePadding(
    val top: Double,
    val left: Double,
    val bottom: Double,
    val right: Double,
)

/**
 * Pure camera offset and bounds padding math accounting for bottom detail sheets and wide side panels.
 */
object CameraMath {
    private const val METERS_PER_DEGREE = 111_320.0
    private const val BASE_PADDING = 40.0
    // Room for the chip and the buttons at the top, as on iOS.
    private const val PHONE_TOP_PADDING = 130.0
    private const val WIDE_TOP_PADDING = 100.0
    private const val WIDE_RIGHT_PADDING = 80.0
    private const val MIN_PHONE_BOTTOM_PADDING = 350.0

    /**
     * Shifts the target camera center so that `(latitude, longitude)` appears centered inside the
     * unobscured map viewport above [bottomInset] and to the right of [leadingInset].
     */
    fun flyCenter(
        latitude: Double,
        longitude: Double,
        metersPerPoint: Double,
        bottomInset: Double,
        leadingInset: Double = 0.0,
    ): Coordinate {
        val safeMpp = if (metersPerPoint.isFinite() && metersPerPoint > 0.0) metersPerPoint else 1.0
        val latShiftMeters = (bottomInset.coerceAtLeast(0.0) * 0.5) * safeMpp
        val lonShiftMeters = (leadingInset.coerceAtLeast(0.0) * 0.5) * safeMpp

        val dLat = latShiftMeters / METERS_PER_DEGREE
        val cosLat = cos(Math.toRadians(latitude)).coerceAtLeast(1e-4)
        val dLon = lonShiftMeters / (METERS_PER_DEGREE * cosLat)

        return Coordinate(
            latitude = latitude - dLat,
            longitude = longitude - dLon,
        )
    }

    /**
     * Computes camera bounds padding in dp for phone bottom sheets (`!wide`) and tablet side panels (`wide`).
     */
    fun fitPadding(
        bottomInset: Double,
        leadingInset: Double = 0.0,
        wide: Boolean = false,
        viewportHeightDp: Double? = null,
    ): EdgePadding {
        val raw = if (wide) {
            EdgePadding(
                top = WIDE_TOP_PADDING,
                left = leadingInset.coerceAtLeast(0.0) + BASE_PADDING,
                bottom = bottomInset.coerceAtLeast(0.0) + BASE_PADDING,
                right = WIDE_RIGHT_PADDING,
            )
        } else {
            EdgePadding(
                top = PHONE_TOP_PADDING,
                left = BASE_PADDING,
                bottom = maxOf(MIN_PHONE_BOTTOM_PADDING, bottomInset.coerceAtLeast(0.0) + BASE_PADDING),
                right = BASE_PADDING,
            )
        }
        if (viewportHeightDp == null || !viewportHeightDp.isFinite() || viewportHeightDp <= 0.0) {
            return raw
        }
        // Keep at least 120dp of vertical interior space on compact/landscape screens so newLatLngBounds never throws.
        val maxVertical = (viewportHeightDp - 120.0).coerceAtLeast(40.0)
        val totalVertical = raw.top + raw.bottom
        if (totalVertical <= maxVertical) return raw
        val scale = maxVertical / totalVertical
        return raw.copy(top = raw.top * scale, bottom = raw.bottom * scale)
    }
}
