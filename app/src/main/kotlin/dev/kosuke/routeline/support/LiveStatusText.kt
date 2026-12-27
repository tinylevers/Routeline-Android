package dev.kosuke.routeline.support

import dev.kosuke.routeline.core.VehicleSample
import java.time.Instant
import kotlin.math.roundToInt

/**
 * What the status line over the map says. It must say "Offline" whenever the phone has no connection, and not read like a
 * feed that is merely late.
 */
object LiveStatusText {
    /** Positions older than this are called delayed. */
    const val LATE_SECONDS = 90.0

    sealed interface Line {
        data object Offline : Line
        data class OfflineAged(val seconds: Int) : Line
        data object Connecting : Line
        /** The feed answers, and there is no bus in it: the small hours, mostly. */
        data object NoBuses : Line
        data object NotAnswering : Line
        data class Failing(val seconds: Int) : Line
        data class Delayed(val seconds: Int) : Line
        data class Live(val buses: Int, val seconds: Int) : Line
    }

    /**
     * [ageSeconds] is how old the positions on screen are (null before the first bus has been seen), [offline] that the
     * phone has no connection, [failing] that the last request failed for another reason and [answered] that the feed has
     * answered at least once.
     */
    fun line(ageSeconds: Double?, buses: Int, offline: Boolean, failing: Boolean, answered: Boolean = false): Line {
        val seconds = ageSeconds?.takeIf { it.isFinite() && it >= 0.0 }?.roundToInt()
        return when {
            offline -> seconds?.let { Line.OfflineAged(it) } ?: Line.Offline
            seconds == null && failing -> Line.NotAnswering
            seconds == null -> if (answered) Line.NoBuses else Line.Connecting
            failing -> Line.Failing(seconds)
            (ageSeconds ?: 0.0) > LATE_SECONDS -> Line.Delayed(seconds)
            else -> Line.Live(buses, seconds)
        }
    }

    /** The age of the middle report, so that one bus that stopped reporting does not age them all. */
    fun positionAge(vehicles: List<VehicleSample>, now: Instant): Double? {
        val ages = vehicles.mapNotNull { vehicle ->
            vehicle.timestamp?.let { (now.toEpochMilli() - it.toEpochMilli()) / 1000.0 }
        }.sorted()
        return if (ages.isEmpty()) null else ages[ages.size / 2].coerceAtLeast(0.0)
    }
}
