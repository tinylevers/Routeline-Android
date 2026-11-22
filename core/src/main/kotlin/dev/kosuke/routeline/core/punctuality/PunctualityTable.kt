package dev.kosuke.routeline.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneId
import kotlin.math.min
import kotlin.math.roundToInt

/** Aggregated punctuality summary for a single route/hour or stop/two-hour cell. */
@Serializable
data class PunctualityCell(
    val n: Int,
    val early: Int,
    val late: Int,
    val p10: Int,
    val p50: Int,
    val p90: Int,
) {
    val onTime: Int get() = (n - early - late).coerceAtLeast(0)
    val earlyShare: Double get() = if (n > 0) early.toDouble() / n else 0.0
    val lateShare: Double get() = if (n > 0) late.toDouble() / n else 0.0
    val onTimeShare: Double get() = if (n > 0) onTime.toDouble() / n else 0.0

    companion object {
        const val EARLY_THRESHOLD: Double = -60.0
        const val LATE_THRESHOLD: Double = 300.0

        /** Aggregates finite delay samples in seconds into a [PunctualityCell], or `null` if empty. */
        fun fromDelays(delays: List<Double>): PunctualityCell? {
            val finite = delays.filter { it.isFinite() }.sorted()
            if (finite.isEmpty()) return null

            val n = finite.size
            var early = 0
            var late = 0
            for (d in finite) {
                if (d < EARLY_THRESHOLD) {
                    early++
                } else if (d > LATE_THRESHOLD) {
                    late++
                }
            }

            fun percentile(p: Double): Int {
                val index = min(n - 1, (p * n).toInt())
                return finite[index]
                    .coerceIn(Int.MIN_VALUE.toDouble(), Int.MAX_VALUE.toDouble())
                    .roundToInt()
            }

            return PunctualityCell(
                n = n,
                early = early,
                late = late,
                p10 = percentile(0.10),
                p50 = percentile(0.50),
                p90 = percentile(0.90),
            )
        }
    }
}

/** Empirical prediction error quantiles for a given look-ahead [horizon] in seconds. */
@Serializable
data class PredictionBin(
    val horizon: Int,
    val n: Int,
    val q05: Int,
    val q50: Int,
    val q95: Int,
)

/** Calibrated arrival uncertainty window (seconds relative to the predicted time). */
data class PredictionWindow(
    val earliest: Double,
    val latest: Double,
)

/** Precomputed historical punctuality and prediction-accuracy table for offline lookup. */
@Serializable
data class PunctualityTable(
    @Serializable(with = IsoInstantSerializer::class)
    val generated: Instant,
    val firstDay: String,
    val lastDay: String,
    val days: Int,
    val observations: Int,
    val routeCells: Map<String, PunctualityCell>,
    val stopCells: Map<String, PunctualityCell>,
    val predictionBins: List<PredictionBin> = emptyList(),
) {
    /** Granularity of a [Match] lookup result. */
    enum class Scope {
        STOP,
        ROUTE,
    }

    /** Matched punctuality cell along with the scope, day type, and hour it came from. */
    data class Match(
        val cell: PunctualityCell,
        val scope: Scope,
        val dayType: DayType,
        val hour: Int,
    )

    /** One hour's punctuality slice for chart display. */
    data class HourSlice(
        val hour: Int,
        val cell: PunctualityCell,
    ) {
        val id: Int get() = hour
    }

    /** Rolled-up punctuality totals across all qualifying hours for a route or stop. */
    data class Totals(
        val n: Int,
        val early: Int,
        val late: Int,
    ) {
        val onTime: Int get() = (n - early - late).coerceAtLeast(0)
        val earlyShare: Double get() = if (n > 0) early.toDouble() / n else 0.0
        val lateShare: Double get() = if (n > 0) late.toDouble() / n else 0.0
        val onTimeShare: Double get() = if (n > 0) onTime.toDouble() / n else 0.0
    }

    /**
     * Looks up the best matching punctuality cell at [at] in [zoneId], preferring [stop] over
     * route-wide aggregates and checking `[hour, hour - 1, hour + 1]` in `0..23`.
     */
    fun match(route: String, stop: String?, at: Instant, zoneId: ZoneId): Match? {
        val zoned = at.atZone(zoneId)
        val dayType = DayType.from(ServiceDate.from(at, zoneId), zoneId)
        val hour = zoned.hour
        val candidateHours = listOf(hour, hour - 1, hour + 1).filter { it in 0..23 }

        if (stop != null) {
            for (h in candidateHours) {
                val cell = stopCells[stopKey(route, stop, dayType, h)] ?: continue
                if (cell.n >= MINIMUM_STOP) {
                    return Match(cell = cell, scope = Scope.STOP, dayType = dayType, hour = h)
                }
            }
        }

        for (h in candidateHours) {
            val cell = routeCells[routeKey(route, dayType, h)] ?: continue
            if (cell.n >= MINIMUM_ROUTE) {
                return Match(cell = cell, scope = Scope.ROUTE, dayType = dayType, hour = h)
            }
        }

        return null
    }

    /** Returns qualifying hourly slices (`0..23`) for [route] (or [stop] on [route]) on [dayType]. */
    fun hourly(route: String, stop: String? = null, dayType: DayType): List<HourSlice> {
        val result = mutableListOf<HourSlice>()
        for (h in 0..23) {
            val cell = if (stop != null) {
                stopCells[stopKey(route, stop, dayType, h)]?.takeIf { it.n >= MINIMUM_STOP }
            } else {
                routeCells[routeKey(route, dayType, h)]?.takeIf { it.n >= MINIMUM_ROUTE }
            }
            if (cell != null) {
                result.add(HourSlice(hour = h, cell = cell))
            }
        }
        return result
    }

    /**
     * Totals qualifying observations for [route] (or [stop] on [route]) on [dayType],
     * counting each 2-hour stop block only once.
     */
    fun totals(route: String, stop: String? = null, dayType: DayType): Totals? {
        var totalN = 0
        var totalEarly = 0
        var totalLate = 0

        if (stop != null) {
            for (block in 0 until 12) {
                val cell = stopCells[stopKey(route, stop, dayType, block * 2)] ?: continue
                if (cell.n < MINIMUM_STOP) continue
                totalN += cell.n
                totalEarly += cell.early
                totalLate += cell.late
            }
        } else {
            for (h in 0..23) {
                val cell = routeCells[routeKey(route, dayType, h)] ?: continue
                if (cell.n < MINIMUM_ROUTE) continue
                totalN += cell.n
                totalEarly += cell.early
                totalLate += cell.late
            }
        }

        return if (totalN == 0) null else Totals(n = totalN, early = totalEarly, late = totalLate)
    }

    /** Returns the empirical prediction uncertainty window for a lead time of [predictedInSeconds]. */
    fun window(predictedInSeconds: Double): PredictionWindow? {
        if (!predictedInSeconds.isFinite()) return null
        val bin = predictionBins
            .sortedBy { it.horizon }
            .firstOrNull { it.horizon.toDouble() >= predictedInSeconds }
            ?: return null
        if (bin.n < MIN_BIN_OBSERVATIONS) return null
        return PredictionWindow(
            earliest = (-bin.q95.toLong()).toDouble(),
            latest = (-bin.q05.toLong()).toDouble(),
        )
    }

    companion object {
        const val MINIMUM_ROUTE: Int = 30
        const val MINIMUM_STOP: Int = 12
        private const val MIN_BIN_OBSERVATIONS: Int = 100

        val EMPTY: PunctualityTable = PunctualityTable(
            generated = Instant.EPOCH,
            firstDay = "",
            lastDay = "",
            days = 0,
            observations = 0,
            routeCells = emptyMap(),
            stopCells = emptyMap(),
        )

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        fun routeKey(route: String, dayType: DayType, hour: Int): String =
            "$route|${dayType.rawValue}|$hour"

        fun stopKey(route: String, stop: String, dayType: DayType, hour: Int): String =
            "$route|$stop|${dayType.rawValue}|${hour.coerceIn(0, 23) / 2}"

        fun encodeJson(table: PunctualityTable): String =
            json.encodeToString(serializer(), table)

        fun decodeJson(raw: String): PunctualityTable =
            json.decodeFromString(serializer(), raw)
    }
}
