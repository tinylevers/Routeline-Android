package dev.kosuke.routeline.core

/**
 * Tracks a rolling window of recent GTFS-Realtime feed publish ages to estimate
 * optimal polling cadence without hammering the server ahead of new publications.
 */
class PublishLag {
    private val ages = ArrayDeque<Double>(WINDOW_SIZE)

    /** Estimated publish lag in seconds, clamped to `[2.5, 20.0]`. */
    val estimate: Double
        get() = (ages.minOrNull() ?: DEFAULT_LAG_SECONDS).coerceIn(MIN_LAG_SECONDS, MAX_LAG_SECONDS)

    /** Records an observed feed age in seconds, ignoring invalid or outlier values. */
    fun note(age: Double) {
        if (!age.isFinite() || age < 0.0 || age >= MAX_VALID_AGE_SECONDS) return
        if (ages.size == WINDOW_SIZE) {
            ages.removeFirst()
        }
        ages.addLast(age)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PublishLag) return false
        return ages == other.ages
    }

    override fun hashCode(): Int = ages.hashCode()

    override fun toString(): String = "PublishLag(ages=$ages, estimate=$estimate)"

    private companion object {
        const val WINDOW_SIZE = 10
        const val DEFAULT_LAG_SECONDS = 4.0
        const val MIN_LAG_SECONDS = 2.5
        const val MAX_LAG_SECONDS = 20.0
        const val MAX_VALID_AGE_SECONDS = 60.0
    }
}
