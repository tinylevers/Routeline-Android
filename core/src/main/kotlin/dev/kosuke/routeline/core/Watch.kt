package dev.kosuke.routeline.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant

/** Type of condition a route watch rule checks for. */
@Serializable
enum class WatchKind(val wireName: String) {
    @SerialName("late")
    LATE("late"),

    @SerialName("early")
    EARLY("early"),

    @SerialName("alert")
    ALERT("alert"),
}

/** Specific route + destination headsign pair watched by a user. */
@Serializable
data class WatchLine(
    val routeId: String,
    val headsign: String,
)

/** Notification-ready watch trigger produced by [WatchEvaluator]. */
data class WatchEvent(
    val kind: WatchKind,
    val routeId: String,
    val buses: Int,
    val seconds: Int,
    val alertId: String,
    val headline: String,
    val detail: String,
    val headsign: String = "",
    val directionName: String = "",
) {
    /** Stable deduplication key used by [WatchLedger]. */
    val id: String
        get() = "${kind.wireName}|$routeId|$headsign|$directionName|$alertId"

    /** Leading ASCII digits before the first `-` in [headsign], or `null` if absent. */
    val patternNumber: String?
        get() {
            val dash = headsign.indexOf('-')
            if (dash <= 0) return null
            val prefix = headsign.substring(0, dash)
            return if (prefix.all { it in '0'..'9' }) prefix else null
        }

    /** Destination text with any leading [patternNumber] prefix stripped. */
    val destination: String
        get() {
            val num = patternNumber ?: return headsign
            return headsign.substring(num.length + 1)
        }
}

/** Evaluates current service status and alerts against watched routes, lines, and thresholds. */
object WatchEvaluator {
    const val ALERT_LOOK_AHEAD_SECONDS: Long = 24L * 3600L

    private data class LineGroupKey(
        val headsign: String,
        val directionName: String,
    )

    private val eventOrder = compareBy<WatchEvent> { it.routeId }
        .thenBy { it.kind.wireName }
        .thenBy { it.headsign }
        .thenBy { it.directionName }
        .thenBy { it.alertId }

    fun evaluate(
        status: ServiceStatus?,
        alerts: List<ServiceAlert>,
        now: Instant,
        routes: Set<String>,
        lines: Set<WatchLine> = emptySet(),
        kinds: Set<WatchKind>,
        lateAfter: Double = ServiceStatusBuilder.LATE_THRESHOLD,
        earlyAfter: Double = -ServiceStatusBuilder.EARLY_THRESHOLD,
    ): List<WatchEvent> {
        if (kinds.isEmpty() || (routes.isEmpty() && lines.isEmpty())) return emptyList()

        val linesByRoute = HashMap<String, MutableSet<String>>()
        for (line in lines) {
            linesByRoute.getOrPut(line.routeId) { HashSet() }.add(line.headsign)
        }

        val events = mutableListOf<WatchEvent>()
        val checkLate = WatchKind.LATE in kinds && lateAfter.isFinite()
        val checkEarly = WatchKind.EARLY in kinds && earlyAfter.isFinite()
        val safeLateAfter = lateAfter.coerceAtLeast(0.0)
        val safeEarlyAfter = earlyAfter.coerceAtLeast(0.0)

        if (status != null && (checkLate || checkEarly)) {
            for (row in status.routes) {
                val watchedDelays = when {
                    row.routeId in routes -> row.busDelays
                    else -> {
                        val headsigns = linesByRoute[row.routeId] ?: continue
                        row.busDelays.filter { it.headsign in headsigns }
                    }
                }
                if (watchedDelays.isEmpty()) continue

                val groups = watchedDelays.groupBy { LineGroupKey(it.headsign, it.directionName) }
                for ((groupKey, groupDelays) in groups) {
                    val finiteDelays = groupDelays.map { it.seconds }.filter { it.isFinite() }
                    if (finiteDelays.isEmpty()) continue

                    if (checkLate) {
                        val lateDelays = finiteDelays.filter { it > safeLateAfter }
                        if (lateDelays.isNotEmpty()) {
                            events.add(
                                WatchEvent(
                                    kind = WatchKind.LATE,
                                    routeId = row.routeId,
                                    buses = lateDelays.size,
                                    seconds = lateDelays.max().roundToIntClamped(),
                                    alertId = "",
                                    headline = "",
                                    detail = "",
                                    headsign = groupKey.headsign,
                                    directionName = groupKey.directionName,
                                ),
                            )
                        }
                    }

                    if (checkEarly) {
                        val earlyDelays = finiteDelays.filter { it < -safeEarlyAfter }
                        if (earlyDelays.isNotEmpty()) {
                            events.add(
                                WatchEvent(
                                    kind = WatchKind.EARLY,
                                    routeId = row.routeId,
                                    buses = earlyDelays.size,
                                    seconds = (-earlyDelays.min()).roundToIntClamped(),
                                    alertId = "",
                                    headline = "",
                                    detail = "",
                                    headsign = groupKey.headsign,
                                    directionName = groupKey.directionName,
                                ),
                            )
                        }
                    }
                }
            }
        }

        if (WatchKind.ALERT in kinds) {
            val alertRoutes = routes + linesByRoute.keys
            val lookAheadEnd = safePlusSeconds(now, ALERT_LOOK_AHEAD_SECONDS)

            for (alert in alerts) {
                val matchedRoutes = alert.routeIds.filter { it in alertRoutes }.distinct()
                if (matchedRoutes.isEmpty()) continue

                val activeOrSoon = alert.isActive(now) || alert.activePeriods.any { period ->
                    val start = period.start ?: return@any false
                    start.isAfter(now) &&
                        !start.isAfter(lookAheadEnd) &&
                        (period.end == null || !period.end.isBefore(start))
                }
                if (!activeOrSoon) continue

                for (routeId in matchedRoutes) {
                    events.add(
                        WatchEvent(
                            kind = WatchKind.ALERT,
                            routeId = routeId,
                            buses = 0,
                            seconds = 0,
                            alertId = alert.entityId,
                            headline = alert.header,
                            detail = alert.detail,
                        ),
                    )
                }
            }
        }

        events.sortWith(eventOrder)
        return events
    }
}

/** Tracks recently notified [WatchEvent] IDs to prevent duplicate or noisy repeat notifications. */
class WatchLedger(told: Map<String, Instant> = emptyMap()) {
    private val entries: MutableMap<String, Instant> = told.toMutableMap()

    val told: Map<String, Instant>
        get() = entries.toMap()

    /**
     * Filters [events] to those not yet notified (or eligible to repeat after [REPEAT_AFTER_SECONDS]
     * for non-alert events), pruning entries older than [FORGET_AFTER_SECONDS].
     */
    fun fresh(events: List<WatchEvent>, now: Instant): List<WatchEvent> {
        val forgetCutoff = safeMinusSeconds(now, FORGET_AFTER_SECONDS)
        entries.entries.removeIf { (_, notifiedAt) -> notifiedAt.isBefore(forgetCutoff) }

        val repeatCutoff = safeMinusSeconds(now, REPEAT_AFTER_SECONDS)
        val emitted = mutableListOf<WatchEvent>()
        for (event in events) {
            val previous = entries[event.id]
            val shouldEmit = when {
                previous == null -> true
                event.kind == WatchKind.ALERT -> false
                else -> !previous.isAfter(repeatCutoff)
            }
            if (shouldEmit) {
                entries[event.id] = now
                emitted.add(event)
            }
        }
        return emitted
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is WatchLedger) return false
        return entries == other.entries
    }

    override fun hashCode(): Int = entries.hashCode()

    @Serializable
    private data class Payload(
        val told: Map<String, @Serializable(with = IsoInstantSerializer::class) Instant> = emptyMap(),
    )

    companion object {
        const val REPEAT_AFTER_SECONDS: Long = 45L * 60L
        const val FORGET_AFTER_SECONDS: Long = 7L * 24L * 3600L

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        fun encodeJson(ledger: WatchLedger): String =
            json.encodeToString(Payload.serializer(), Payload(told = ledger.told))

        fun decodeJson(raw: String): WatchLedger =
            WatchLedger(told = json.decodeFromString(Payload.serializer(), raw).told)
    }
}
