package dev.kosuke.routeline.support

import kotlin.math.roundToInt

/**
 * Builds the top-left status pill text, ensuring device offline state is never confused with
 * transit feed lag or server errors.
 */
object LiveStatusText {
    fun pill(
        ageSeconds: Double?,
        buses: Int,
        offline: Boolean,
        failing: Boolean,
        late: Boolean,
    ): String {
        val age = ageSeconds?.takeIf { it.isFinite() && it >= 0.0 }?.roundToInt()
        if (offline) {
            return if (age != null && buses > 0) {
                "Offline \u00B7 last update ${age}s ago"
            } else {
                "Offline \u00B7 timetable only"
            }
        }
        if (failing) {
            return if (age != null && buses > 0) {
                "Feed error \u00B7 ${age}s old"
            } else {
                "Feed unavailable \u00B7 timetable only"
            }
        }
        if (age == null) {
            return "Connecting\u2026"
        }
        if (late) {
            return "Feed delayed \u00B7 ${age}s ago"
        }
        return "$buses buses \u00B7 ${age}s ago"
    }
}
