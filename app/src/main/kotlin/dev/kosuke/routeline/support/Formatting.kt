package dev.kosuke.routeline.support

import dev.kosuke.routeline.core.Arrival
import dev.kosuke.routeline.core.Compass
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

private val UPPERCASE_TOKENS = setOf(
    "UW",
    "VA",
    "MATC",
    "SW",
    "SE",
    "NW",
    "NE",
    "N",
    "S",
    "E",
    "W",
    "II",
    "III",
    "IV",
    "US",
    "WI",
)

private val LOWERCASE_JOINERS = setOf(
    "via",
    "at",
    "to",
    "and",
    "of",
    "on",
    "in",
    "for",
    "by",
)

/** Converts an all-caps GTFS headsign into human-friendly title casing while preserving acronyms. */
fun String.prettyHeadsign(): String {
    val trimmed = trim()
    if (trimmed.isEmpty()) return ""

    val out = StringBuilder(trimmed.length)
    var wordStart = 0
    var wordIndex = 0
    var i = 0
    while (i <= trimmed.length) {
        val isSep = i == trimmed.length || trimmed[i] == ' ' || trimmed[i] == '/' || trimmed[i] == '-'
        if (isSep) {
            if (i > wordStart) {
                val rawWord = trimmed.substring(wordStart, i)
                out.append(formatHeadsignWord(rawWord, isFirst = wordIndex == 0))
                wordIndex++
            }
            if (i < trimmed.length) {
                out.append(trimmed[i])
            }
            wordStart = i + 1
        }
        i++
    }
    return out.toString()
}

private fun formatHeadsignWord(word: String, isFirst: Boolean): String {
    val upper = word.uppercase(Locale.US)
    if (upper in UPPERCASE_TOKENS) return upper
    val lower = word.lowercase(Locale.US)
    if (!isFirst && lower in LOWERCASE_JOINERS) return lower
    return lower.replaceFirstChar { ch ->
        if (ch.isLowerCase()) ch.titlecase(Locale.US) else ch.toString()
    }
}

/** Compact inline delay badge (`+3` or `−2`) for timetable cells. */
data class DelayMark(
    val text: String,
    val minutes: Int,
)

/** Formats times, durations, arrival countdowns, and delay badges in the transit agency's time zone. */
class TimeText(
    val zoneId: ZoneId,
    val clockFormat: ClockFormat = ClockFormat.SYSTEM,
    val arrivalStyle: ArrivalStyle = ArrivalStyle.COUNTDOWN,
    private val isSystem24Hour: Boolean = false,
) {
    private val use24Hour: Boolean
        get() = when (clockFormat) {
            ClockFormat.TWENTY_FOUR_HOUR -> true
            ClockFormat.TWELVE_HOUR -> false
            ClockFormat.SYSTEM -> isSystem24Hour
        }

    fun clock(instant: Instant): String {
        val zoned = instant.atZone(zoneId)
        val formatter = if (use24Hour) CLOCK_24 else CLOCK_12
        return formatter.format(zoned)
    }

    fun hourLabel(instant: Instant): String {
        val zoned = instant.atZone(zoneId)
        val formatter = if (use24Hour) HOUR_24 else HOUR_12
        return formatter.format(zoned)
    }

    fun minuteLabel(instant: Instant): String =
        MINUTE_FMT.format(instant.atZone(zoneId))

    fun arrival(arrival: Arrival, now: Instant): String {
        if (arrival.cancelled) return "Cancelled"
        if (arrivalStyle == ArrivalStyle.CLOCK) return clock(arrival.expected)
        val mins = arrival.minutes(now)
        return when {
            arrival.hasGone(now) -> "${abs(mins).coerceAtLeast(1)}m ago"
            mins <= 0 -> "Now"
            mins < 60 -> "$mins min"
            else -> clock(arrival.expected)
        }
    }

    fun clockRange(start: Instant, end: Instant): String =
        "${clock(start)}\u2013${clock(end)}"

    companion object {
        private val CLOCK_24: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
        private val CLOCK_12: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
        private val HOUR_24: DateTimeFormatter = DateTimeFormatter.ofPattern("HH", Locale.US)
        private val HOUR_12: DateTimeFormatter = DateTimeFormatter.ofPattern("h a", Locale.US)
        private val MINUTE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("mm", Locale.US)

        /** Human-readable schedule adherence label (`"On time"`, `"2 min late"`, `"3 min early"`). */
        fun delay(seconds: Int?): String? {
            if (seconds == null) return null
            if (abs(seconds.toLong()) < 30L) return "On time"
            val mins = (seconds / 60.0).roundToInt()
            return when {
                mins > 0 -> "$mins min late"
                mins < 0 -> "${-mins} min early"
                else -> "On time"
            }
        }

        /** Compact `+N` / `−N` delay mark when deviation is at least 30 seconds, else `null`. */
        fun delayMark(seconds: Int): DelayMark? {
            if (abs(seconds.toLong()) < 30L) return null
            val mins = (seconds / 60.0).roundToInt()
            if (mins == 0) return null
            val text = if (mins > 0) "+$mins" else "\u2212${-mins}"
            return DelayMark(text = text, minutes = mins)
        }

        /** Formats a duration in seconds as `"N min"` or `"Xh Ym"`. */
        fun duration(seconds: Double): String {
            if (!seconds.isFinite() || seconds <= 0.0) return "1 min"
            val totalMins = maxOf(1, (seconds / 60.0).roundToInt())
            if (totalMins < 60) return "$totalMins min"
            val hours = totalMins / 60
            val remMins = totalMins % 60
            return if (remMins == 0) "${hours}h" else "${hours}h ${remMins}m"
        }

        fun minutesLabel(minutes: Int): String = when {
            minutes <= 0 -> "Now"
            minutes < 60 -> "$minutes min"
            else -> duration(minutes * 60.0)
        }

        fun distance(meters: Double): String {
            if (!meters.isFinite() || meters <= 0.0) return "0 m"
            return if (meters < 1_000.0) {
                "${meters.roundToInt()} m"
            } else {
                String.format(Locale.US, "%.1f km", meters / 1_000.0)
            }
        }

        fun minuteRange(earliest: Instant, latest: Instant, from: Instant): String {
            val minA = maxOf(0, floor((earliest.epochSecond - from.epochSecond) / 60.0).toInt())
            val minB = maxOf(minA, ceil((latest.epochSecond - from.epochSecond) / 60.0).toInt())
            return if (minA == minB) "$minA min" else "$minA\u2013$minB min"
        }

        fun formatBytes(bytes: Long): String = when {
            bytes < 1_024L -> "$bytes B"
            bytes < 1_024L * 1_024L -> String.format(Locale.US, "%.1f KB", bytes / 1_024.0)
            else -> String.format(Locale.US, "%.2f MB", bytes / (1_024.0 * 1_024.0))
        }
    }
}

/** UI helpers for stop compass headings. */
object CompassUi {
    fun bound(degrees: Int?): String? = Compass.bound(degrees)

    fun arrowDegrees(degrees: Int?): Float? =
        degrees?.let { (((it % 360) + 360) % 360).toFloat() }
}

/**
 * Overflow-safe difference in seconds between two [Instant] values without calling `toEpochMilli()`.
 */
internal fun safeSecondsBetween(from: Instant, to: Instant): Double =
    (to.epochSecond - from.epochSecond).toDouble() +
        (to.nano - from.nano) / 1_000_000_000.0

/**
 * Formats a GTFS headsign for display, stripping a leading numeric pattern prefix (such as
 * `"2-"` in `"2-AIRPORT"`) while preserving hyphenated names like `"UW-MADISON"`.
 */
internal fun String.formatDestinationHeadsign(hasPatternPrefix: Boolean): String {
    val body = if (hasPatternPrefix) substringAfter('-', this) else this
    return body.prettyHeadsign().ifBlank { prettyHeadsign() }
}
