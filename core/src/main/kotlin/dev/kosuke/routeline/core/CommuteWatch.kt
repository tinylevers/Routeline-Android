package dev.kosuke.routeline.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/**
 * "My bus": the stop where the rider gets on, the routes they take from it, and the days and hours they take them.
 *
 * A rider does not care that a route is late in general; they care about the bus they will catch. A rule names that bus
 * by where and when, and only trips calling at the stop inside the rule's hours on its days produce notices.
 */
@Serializable
data class WatchRule(
    val id: String = UUID.randomUUID().toString(),
    @SerialName("stopID")
    val stopId: String,
    /** The routes watched at the stop; empty means every route that calls there. */
    @SerialName("routeIDs")
    val routeIds: List<String> = emptyList(),
    /** Days of the week, Monday = 0 .. Sunday = 6 (matching [ServiceDate.weekdayIndex]). */
    val days: List<Int> = listOf(0, 1, 2, 3, 4),
    /** Hours the rider takes a bus there, in minutes after midnight local time. */
    val startMinute: Int = 7 * 60 + 30,
    val endMinute: Int = 8 * 60 + 30,
    val enabled: Boolean = true,
) {
    /** True when a trip calling at the stop at [scheduled] is on one of the rider's days and inside their hours. */
    fun covers(scheduled: Instant, zoneId: ZoneId): Boolean {
        val (weekday, minute) = position(scheduled, zoneId)
        return weekday in days && minute in startMinute..endMinute
    }

    /**
     * True from [CommuteWatch.LOOK_AHEAD_SECONDS] before the first bus until [CommuteWatch.OPENING_GRACE_SECONDS]
     * after the last one: the only time the app needs fresh predictions for this rule or has anything to say about it.
     */
    fun isOpen(at: Instant, zoneId: ZoneId): Boolean {
        val (weekday, minute) = position(at, zoneId)
        val early = startMinute - (CommuteWatch.LOOK_AHEAD_SECONDS / 60L).toInt()
        val late = endMinute + (CommuteWatch.OPENING_GRACE_SECONDS / 60L).toInt()
        if (weekday in days && minute in early..late) return true
        // Midnight spillover: rule ending near 23:59 stays open past midnight.
        val yesterday = (weekday + 6) % 7
        if (yesterday in days && (minute + 1_440) in early..late) return true
        // Pre-midnight look-ahead: rule starting between 00:00 and 00:29 opens the night before.
        val tomorrow = (weekday + 1) % 7
        if (tomorrow in days && (minute - 1_440) in early..late) return true
        return false
    }

    /** When the rule next opens after [after], or `null` when it never does (no days, or disabled). */
    fun nextOpening(after: Instant, zoneId: ZoneId): Instant? {
        if (!enabled || days.isEmpty()) return null
        val openingMinutes = startMinute - (CommuteWatch.LOOK_AHEAD_SECONDS / 60L).toInt()
        val baseDate = after.atZone(zoneId).toLocalDate()
        for (offset in 0L..8L) {
            val day = baseDate.plusDays(offset)
            val weekday = day.dayOfWeek.value - 1
            if (weekday !in days) continue
            // Counted on the clock face, so a daylight saving change that morning does not shift it by an hour.
            val moment = day.atStartOfDay().plusMinutes(openingMinutes.toLong()).atZone(zoneId).toInstant()
            if (moment.isAfter(after)) return moment
        }
        return null
    }

    private companion object {
        fun position(moment: Instant, zoneId: ZoneId): Pair<Int, Int> {
            val zdt = moment.atZone(zoneId)
            val weekday = zdt.dayOfWeek.value - 1
            val minute = zdt.hour * 60 + zdt.minute
            return weekday to minute
        }
    }
}

/** Something worth telling the rider about one of their commute buses. */
data class WatchNotice(
    /** One per rule and trip: showing it again replaces the earlier one instead of adding another. */
    val id: String,
    val ruleId: String,
    val stopId: String,
    val routeId: String,
    val headsign: String,
    val kind: Kind,
    val scheduled: Instant,
    val expected: Instant,
    /** Minutes from the timetable, rounded: positive when late, negative when early, 0 for a cancelled trip. */
    val minutes: Int,
) {
    @Serializable
    enum class Kind(val wireName: String) {
        @SerialName("late")
        LATE("late"),

        @SerialName("early")
        EARLY("early"),

        @SerialName("cancelled")
        CANCELLED("cancelled"),
    }

    /** "2" for "2-EPIC CAMPUS": the number that tells the destinations of a route apart, or `""` if none. */
    val patternNumber: String
        get() {
            val dash = headsign.indexOf('-')
            if (dash <= 0) return ""
            val prefix = headsign.substring(0, dash)
            return if (prefix.all { it in '0'..'9' }) prefix else ""
        }

    /** The destination without its leading pattern number ("EPIC CAMPUS"). */
    val destination: String
        get() {
            val num = patternNumber
            if (num.isEmpty()) return headsign
            return headsign.substring(num.length + 1)
        }
}

/** A notice that has been shown, so that it is not shown twice and can be updated or taken away. */
@Serializable
data class DeliveredNotice(
    val id: String,
    val kind: WatchNotice.Kind,
    val minutes: Int,
    @Serializable(with = IsoInstantSerializer::class)
    val at: Instant,
)

/** What to do with notifications now: show these as new, quietly change these, take these away. */
data class WatchPlan(
    val post: List<WatchNotice> = emptyList(),
    val refresh: List<WatchNotice> = emptyList(),
    val remove: List<String> = emptyList(),
)

/** Combined output of [CommuteWatch.plan]: the notification actions and updated delivery ledger. */
data class WatchPlanResult(
    val plan: WatchPlan,
    val delivered: Map<String, DeliveredNotice>,
)

object CommuteWatch {
    /** How long before its timetable time a bus is looked at: a rider can still act on news this early. */
    const val LOOK_AHEAD_SECONDS: Long = 30L * 60L

    /** How long after the last bus of a rule the rule stays open, for a bus that runs late. */
    const val OPENING_GRACE_SECONDS: Long = 20L * 60L

    /** A shown notice is changed only when its minutes moved at least this much, so that it does not flicker. */
    const val CHANGE_MINUTES: Int = 2

    /** The most notices on screen at one time; the rest follow as earlier buses pass or recover. */
    const val MOST_AT_ONCE: Int = 3

    /** A record of what was shown is forgotten after this long. */
    const val FORGET_AFTER_SECONDS: Long = 6L * 3600L

    private val noticeOrder = compareBy<WatchNotice> { it.expected }.thenBy { it.id }

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val deliveredMapSerializer = MapSerializer(String.serializer(), DeliveredNotice.serializer())

    /**
     * Notices for the rider's rules at [now]: buses calling at a watched stop inside its rule's hours, within
     * [LOOK_AHEAD_SECONDS], that have a live vehicle and are at least [lateAfter] seconds late or [earlyAfter]
     * seconds early, or are cancelled. A bus the feed knows nothing about is not mentioned.
     */
    fun notices(
        rules: List<WatchRule>,
        schedule: Schedule,
        predictions: List<TripPrediction>,
        vehicles: List<VehicleSample>,
        now: Instant,
        lateAfter: Double,
        earlyAfter: Double,
        kinds: Set<WatchNotice.Kind>,
    ): List<WatchNotice> {
        if (rules.isEmpty() || kinds.isEmpty()) return emptyList()
        val zone = schedule.timeZone
        val result = mutableListOf<WatchNotice>()

        for (rule in rules) {
            if (!rule.enabled || !rule.isOpen(now, zone)) continue
            val allowedRoutes = rule.routeIds.toSet()
            val arrivals = Arrivals.upcoming(
                schedule = schedule,
                stopId = rule.stopId,
                now = now,
                windowSeconds = LOOK_AHEAD_SECONDS,
                predictions = predictions,
                vehicles = vehicles,
                limit = 100,
            )
            for (arrival in arrivals) {
                if (arrival.hasGone(now)) continue
                if (allowedRoutes.isNotEmpty() && arrival.routeId !in allowedRoutes) continue
                if (!rule.covers(arrival.scheduled, zone)) continue

                val kind: WatchNotice.Kind
                val minutes: Int
                if (arrival.cancelled) {
                    kind = WatchNotice.Kind.CANCELLED
                    minutes = 0
                } else {
                    val delay = arrival.delay ?: continue
                    val delayDouble = delay.toDouble()
                    kind = when {
                        delayDouble >= lateAfter -> WatchNotice.Kind.LATE
                        delayDouble <= -earlyAfter -> WatchNotice.Kind.EARLY
                        else -> continue
                    }
                    minutes = roundHalfAwayFromZero(delayDouble / 60.0)
                }

                if (kind !in kinds) continue
                result.add(
                    WatchNotice(
                        id = "${rule.id}|${arrival.id}",
                        ruleId = rule.id,
                        stopId = rule.stopId,
                        routeId = arrival.routeId,
                        headsign = arrival.headsign,
                        kind = kind,
                        scheduled = arrival.scheduled,
                        expected = arrival.expected,
                        minutes = minutes,
                    ),
                )
            }
        }

        result.sortWith(noticeOrder)
        return result
    }

    /**
     * Decides what to show: new notices are posted soonest-first up to [MOST_AT_ONCE]; previously shown notices whose
     * kind changed or whose delay moved by at least [CHANGE_MINUTES] are refreshed quietly; notices that are no longer
     * true (recovered or passed) are removed. Returns the plan and updated delivery record.
     */
    fun plan(
        notices: List<WatchNotice>,
        delivered: Map<String, DeliveredNotice>,
        now: Instant,
    ): WatchPlanResult {
        val record = delivered
            .filterValues { secondsBetween(it.at, now) < FORGET_AFTER_SECONDS.toDouble() }
            .toMutableMap()
        val currentIds = notices.mapTo(HashSet(notices.size)) { it.id }
        val remove = record.keys.filter { it !in currentIds }.sorted()
        for (id in remove) {
            record.remove(id)
        }

        val post = mutableListOf<WatchNotice>()
        val refresh = mutableListOf<WatchNotice>()
        var room = maxOf(0, MOST_AT_ONCE - record.size)

        for (notice in notices) {
            val old = record[notice.id]
            if (old != null) {
                if (old.kind != notice.kind || abs(old.minutes - notice.minutes) >= CHANGE_MINUTES) {
                    refresh.add(notice)
                    record[notice.id] = DeliveredNotice(
                        id = notice.id,
                        kind = notice.kind,
                        minutes = notice.minutes,
                        at = now,
                    )
                }
            } else if (room > 0) {
                room -= 1
                post.add(notice)
                record[notice.id] = DeliveredNotice(
                    id = notice.id,
                    kind = notice.kind,
                    minutes = notice.minutes,
                    at = now,
                )
            }
        }

        return WatchPlanResult(
            plan = WatchPlan(post = post, refresh = refresh, remove = remove),
            delivered = record.toMap(),
        )
    }

    fun encodeDeliveredJson(delivered: Map<String, DeliveredNotice>): String =
        json.encodeToString(deliveredMapSerializer, delivered)

    fun decodeDeliveredJson(raw: String): Map<String, DeliveredNotice> =
        json.decodeFromString(deliveredMapSerializer, raw)

    private fun roundHalfAwayFromZero(value: Double): Int {
        if (!value.isFinite()) return 0
        val rounded = if (value >= 0.0) floor(value + 0.5) else ceil(value - 0.5)
        return rounded.coerceIn(Int.MIN_VALUE.toDouble(), Int.MAX_VALUE.toDouble()).toInt()
    }
}
