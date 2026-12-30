package dev.kosuke.routeline.core

import java.time.Instant
import kotlin.math.ceil

/**
 * How far the board of a stop reaches back and forward, and what it lists. The rider can ask for earlier departures (an
 * hour more each time) and later ones (three hours more); late at night, when nothing is coming within reach, the board
 * shows when service resumes.
 */
object StopBoard {
    const val DEFAULT_WINDOW_SECONDS: Long = 3L * 3600L
    const val EARLIER_STEP_SECONDS: Long = 3600L
    const val LONGEST_EARLIER_SECONDS: Long = 12L * 3600L
    const val LATER_STEP_SECONDS: Long = 3L * 3600L
    const val LONGEST_WINDOW_SECONDS: Long = 24L * 3600L

    /** How many coming departures are listed for each three hours of reach, so that every step adds rows. */
    private const val ROWS_PER_WINDOW = 40
    private const val RESUME_SEARCH_SECONDS: Long = 30L * 3600L
    private const val RESUME_ROWS = 6

    /** The rows of a board; [isLater] says that they lie beyond the window because nothing is coming within it. */
    data class Board(val arrivals: List<Arrival> = emptyList(), val isLater: Boolean = false)

    fun later(windowSeconds: Long): Long = (windowSeconds + LATER_STEP_SECONDS).coerceAtMost(LONGEST_WINDOW_SECONDS)

    fun earlier(earlierSeconds: Long): Long = (earlierSeconds + EARLIER_STEP_SECONDS).coerceAtMost(LONGEST_EARLIER_SECONDS)

    fun rowLimit(windowSeconds: Long): Int =
        ROWS_PER_WINDOW * ceil(windowSeconds.toDouble() / DEFAULT_WINDOW_SECONDS).toInt().coerceAtLeast(1)

    fun build(
        schedule: Schedule,
        stopId: String,
        now: Instant,
        windowSeconds: Long,
        earlierSeconds: Long,
        predictions: List<TripPrediction>,
        vehicles: List<VehicleSample>,
    ): Board {
        // A bus that will not stop or does not run is listed, so that nobody waits for it, but it is not coming.
        fun coming(list: List<Arrival>): Boolean =
            list.any { !it.hasGone(now) && !it.isUnconfirmed(now) && !it.skipped && !it.cancelled }

        val near = Arrivals.upcoming(
            schedule = schedule,
            stopId = stopId,
            now = now,
            windowSeconds = windowSeconds,
            predictions = predictions,
            vehicles = vehicles,
            limit = rowLimit(windowSeconds),
            earlierSeconds = earlierSeconds,
            includingSkipped = true,
        )
        if (coming(near)) return Board(near)
        val resumed = Arrivals.upcoming(
            schedule = schedule,
            stopId = stopId,
            now = now,
            windowSeconds = RESUME_SEARCH_SECONDS,
            predictions = predictions,
            vehicles = vehicles,
            limit = RESUME_ROWS,
            earlierSeconds = earlierSeconds,
            includingSkipped = true,
        )
        return Board(resumed, isLater = coming(resumed))
    }
}
