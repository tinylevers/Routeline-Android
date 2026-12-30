package dev.kosuke.routeline.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** Static GTFS route metadata. */
data class Route(
    val id: String,
    val shortName: String,
    val longName: String,
    val colorHex: String,
    val textColorHex: String,
    val sortOrder: Int,
)

/** Static GTFS stop metadata. */
data class Stop(
    val id: String,
    val code: String,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val facing: Int? = null,
    val wheelchairBoarding: Int = 0,
)

/** Static GTFS trip metadata. */
data class Trip(
    val id: String,
    val routeId: String,
    val serviceId: String,
    val headsign: String,
    val directionName: String,
    val directionId: Int,
    val shapeId: String,
    val blockId: String,
    val wheelchairAccessible: Int = 0,
) {
    constructor(
        id: String,
        routeId: String,
        serviceId: String,
        headsign: String,
        directionId: Int,
        directionName: String,
        shapeId: String,
    ) : this(
        id,
        routeId,
        serviceId,
        headsign,
        directionName,
        directionId,
        shapeId,
        "",
        0,
    )
}

/** Scheduled arrival and departure (seconds from service-date time origin) for a stop on a trip. */
data class StopTime(
    val stopId: String,
    val sequence: Int,
    val arrival: Int,
    val departure: Int,
    /** False where the timetable says nobody can get on here (`pickup_type` 1)... */
    val boards: Boolean = true,
    /** ...or off (`drop_off_type` 1). */
    val alights: Boolean = true,
)

/** Indexed stop visit linking back to a trip and stop sequence. */
data class StopVisit(
    val tripId: String,
    val sequence: Int,
    val arrival: Int,
    val departure: Int,
    /** False where nobody can get on (`pickup_type` 1). */
    val boards: Boolean = true,
)

/** Resolved scheduled departure instant at a stop. */
data class ScheduledDeparture(
    val tripId: String,
    val routeId: String,
    val headsign: String,
    val directionId: Int,
    val serviceDate: ServiceDate,
    val sequence: Int,
    val time: Instant,
)

/** WGS-84 geographic coordinate. */
data class Coordinate(
    val latitude: Double,
    val longitude: Double,
)

/** Weekly service mask (`Monday=0..Sunday=6`) bounded by inclusive YYYYMMDD bounds. */
data class ServiceCalendar(
    val weekdays: List<Boolean>,
    val startDate: Int,
    val endDate: Int,
)

/**
 * GTFS service date encoded as `YYYYMMDD` (e.g. `20261005`).
 */
data class ServiceDate(val value: Int) : Comparable<ServiceDate> {
    override fun compareTo(other: ServiceDate): Int = value.compareTo(other.value)

    fun toLocalDate(): LocalDate = LocalDate.of(
        value / 10_000,
        (value / 100) % 100,
        value % 100,
    )

    /** Wall-clock midnight (`00:00:00`) of this date in [zoneId]. */
    fun midnight(zoneId: ZoneId): Instant =
        toLocalDate().atStartOfDay(zoneId).toInstant()

    /**
     * GTFS service-day origin: local noon minus 12 hours, so timetable times remain aligned
     * with wall-clock times across DST transitions.
     */
    fun timeOrigin(zoneId: ZoneId): Instant =
        ZonedDateTime.of(toLocalDate(), LocalTime.NOON, zoneId)
            .toInstant()
            .minusSeconds(12L * 3_600L)

    /** Returns the [ServiceDate] offset by [days] calendar days in [zoneId]. */
    @Suppress("UNUSED_PARAMETER")
    fun adding(days: Int, zoneId: ZoneId): ServiceDate =
        fromLocalDate(toLocalDate().plusDays(days.toLong()))

    /** 0-based day of week in [zoneId] (`Monday=0..Sunday=6`). */
    fun weekdayIndex(zoneId: ZoneId): Int =
        toLocalDate().dayOfWeek.value - 1

    companion object {
        fun from(instant: Instant, zoneId: ZoneId): ServiceDate =
            fromLocalDate(instant.atZone(zoneId).toLocalDate())

        /**
         * Returns the latest service date whose [timeOrigin] is at or before [at].
         * On spring-forward eve after 23:00 CST, tomorrow's service day has already started.
         */
        fun latest(at: Instant, zoneId: ZoneId): ServiceDate {
            val today = from(at, zoneId)
            val tomorrow = today.adding(1, zoneId)
            return if (!tomorrow.timeOrigin(zoneId).isAfter(at)) tomorrow else today
        }

        internal fun fromLocalDate(date: LocalDate): ServiceDate =
            ServiceDate(date.year * 10_000 + date.monthValue * 100 + date.dayOfMonth)

        internal fun parseValid(yyyymmdd: Int?): ServiceDate? {
            if (yyyymmdd == null || yyyymmdd < 1_000_0101 || yyyymmdd > 99_991_231) return null
            val year = yyyymmdd / 10_000
            val month = (yyyymmdd / 100) % 100
            val day = yyyymmdd % 100
            return try {
                LocalDate.of(year, month, day)
                ServiceDate(yyyymmdd)
            } catch (_: Exception) {
                null
            }
        }
    }
}

/** Coarse day classification used by schedule and punctuality lookups. */
enum class DayType(val rawValue: Int) {
    WEEKDAY(0),
    WEEKEND(1);

    companion object {
        fun from(date: ServiceDate, zoneId: ZoneId): DayType = when (date.weekdayIndex(zoneId)) {
            5, 6 -> WEEKEND
            else -> WEEKDAY
        }
    }
}

/** Four-way cardinal travel orientation with display label. */
enum class CardinalDirection(val boundLabel: String) {
    NORTH("Northbound"),
    EAST("Eastbound"),
    SOUTH("Southbound"),
    WEST("Westbound"),
}

/** Resolves compass headings in degrees to [CardinalDirection] or bound strings. */
object Compass {
    fun direction(degrees: Int?): CardinalDirection? {
        if (degrees == null) return null
        val quadrant = (((degrees % 360) + 360) % 360 + 45) / 90 % 4
        return when (quadrant) {
            0 -> CardinalDirection.NORTH
            1 -> CardinalDirection.EAST
            2 -> CardinalDirection.SOUTH
            else -> CardinalDirection.WEST
        }
    }

    fun bound(degrees: Int?): String? = direction(degrees)?.boundLabel
}

/**
 * Parses a GTFS `H:MM:SS` or `HH:MM:SS` timestamp into seconds since the service-day origin.
 * Hours `>= 24` are allowed; ASCII spaces are ignored; invalid syntax or overflow returns `null`.
 */
fun parseGTFSTime(text: String): Int? {
    var colonCount = 0
    var part = 0L
    var partDigits = 0
    var hours = 0L
    var minutes = 0L

    for (i in 0 until text.length) {
        val ch = text[i]
        when {
            ch == ' ' -> continue
            ch == ':' -> {
                if (partDigits == 0) return null
                when (colonCount) {
                    0 -> {
                        if (part > Int.MAX_VALUE / 3_600L) return null
                        hours = part
                    }
                    1 -> {
                        if (part >= 60L) return null
                        minutes = part
                    }
                    else -> return null
                }
                colonCount++
                part = 0L
                partDigits = 0
            }
            ch in '0'..'9' -> {
                val digit = ch - '0'
                if (part > (Int.MAX_VALUE.toLong() - digit) / 10L) return null
                part = part * 10L + digit
                partDigits++
            }
            else -> return null
        }
    }

    if (colonCount != 2 || partDigits == 0 || part >= 60L) return null
    val total = hours * 3_600L + minutes * 60L + part
    return if (total > Int.MAX_VALUE) null else total.toInt()
}
