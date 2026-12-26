package dev.kosuke.routeline.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.Arrival
import dev.kosuke.routeline.core.CardinalDirection
import dev.kosuke.routeline.core.Compass
import dev.kosuke.routeline.core.PredictionRefresh
import dev.kosuke.routeline.support.ArrivalStyle
import dev.kosuke.routeline.support.TimeText
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** Localized status pill copy mirroring [dev.kosuke.routeline.support.LiveStatusText.pill]. */
@Composable
internal fun localizedStatusPillText(
    ageSeconds: Double?,
    buses: Int,
    offline: Boolean,
    failing: Boolean,
    late: Boolean,
): String {
    val age = ageSeconds?.takeIf { it.isFinite() && it >= 0.0 }?.roundToInt()
    if (offline) {
        return if (age != null && buses > 0) {
            stringResource(R.string.status_offline_age, age)
        } else {
            stringResource(R.string.status_offline_timetable)
        }
    }
    if (failing) {
        return if (age != null && buses > 0) {
            stringResource(R.string.status_feed_error_age, age)
        } else {
            stringResource(R.string.status_feed_unavailable)
        }
    }
    if (age == null) {
        return stringResource(R.string.status_connecting)
    }
    if (late) {
        return stringResource(R.string.status_feed_delayed, age)
    }
    return pluralStringResource(R.plurals.status_buses_age, buses, buses, age)
}

/** Localized schedule adherence text (`On time`, `3 min late`, `2 min early`). */
@Composable
internal fun localizedDelay(seconds: Int?): String? {
    if (seconds == null) return null
    if (abs(seconds.toLong()) < 30L) return stringResource(R.string.delay_on_time)
    val mins = (seconds / 60.0).roundToInt()
    return when {
        mins > 0 -> stringResource(R.string.delay_min_late, mins)
        mins < 0 -> stringResource(R.string.delay_min_early, -mins)
        else -> stringResource(R.string.delay_on_time)
    }
}

/** Localized arrival countdown or clock display. */
@Composable
internal fun localizedArrival(
    arrival: Arrival,
    now: Instant,
    timeText: TimeText,
): String {
    if (arrival.cancelled) return stringResource(R.string.arrival_cancelled)
    if (timeText.arrivalStyle == ArrivalStyle.CLOCK) return timeText.clock(arrival.expected)
    val mins = arrival.minutes(now)
    return when {
        arrival.hasGone(now) -> stringResource(R.string.arrival_min_ago, abs(mins).coerceAtLeast(1))
        mins <= 0 -> stringResource(R.string.arrival_now)
        mins < 60 -> stringResource(R.string.arrival_min_short, mins)
        else -> timeText.clock(arrival.expected)
    }
}

/** Localized duration display (`12 min`, `1h 5m`, or Japanese equivalents). */
@Composable
internal fun localizedDuration(seconds: Double): String {
    if (!seconds.isFinite() || seconds <= 0.0) return stringResource(R.string.arrival_min_short, 1)
    val totalMins = maxOf(1, (seconds / 60.0).roundToInt())
    if (totalMins < 60) return stringResource(R.string.arrival_min_short, totalMins)
    val hours = totalMins / 60
    val remMins = totalMins % 60
    return if (remMins == 0) {
        stringResource(R.string.duration_hours_short, hours)
    } else {
        stringResource(R.string.duration_hours_minutes_short, hours, remMins)
    }
}

/** Localized minute range for calibrated 90% prediction windows. */
@Composable
internal fun localizedMinuteRange(
    earliest: Instant,
    latest: Instant,
    from: Instant,
): String {
    val minA = maxOf(0, floor((earliest.epochSecond - from.epochSecond) / 60.0).toInt())
    val minB = maxOf(minA, ceil((latest.epochSecond - from.epochSecond) / 60.0).toInt())
    return if (minA == minB) {
        stringResource(R.string.arrival_min_short, minA)
    } else {
        stringResource(R.string.arrival_min_range, minA, minB)
    }
}

/** Localized cardinal direction label for a stop's compass heading. */
@Composable
internal fun localizedBound(degrees: Int?): String? = when (Compass.direction(degrees)) {
    CardinalDirection.NORTH -> stringResource(R.string.compass_northbound)
    CardinalDirection.EAST -> stringResource(R.string.compass_eastbound)
    CardinalDirection.SOUTH -> stringResource(R.string.compass_southbound)
    CardinalDirection.WEST -> stringResource(R.string.compass_westbound)
    null -> null
}

/** Localizes standard GTFS cardinal direction names while preserving custom labels. */
@Composable
internal fun localizedDirectionName(raw: String): String = when (raw.trim().lowercase()) {
    "northbound" -> stringResource(R.string.compass_northbound)
    "eastbound" -> stringResource(R.string.compass_eastbound)
    "southbound" -> stringResource(R.string.compass_southbound)
    "westbound" -> stringResource(R.string.compass_westbound)
    else -> raw
}

/** Localized label for [PredictionRefresh] options. */
@Composable
internal fun localizedPredictionRefresh(choice: PredictionRefresh): String = when (choice) {
    PredictionRefresh.AUTOMATIC -> stringResource(R.string.prediction_refresh_automatic)
    PredictionRefresh.EVERY_30_SECONDS -> stringResource(R.string.prediction_refresh_30s)
    PredictionRefresh.EVERY_MINUTE -> stringResource(R.string.prediction_refresh_1m)
    PredictionRefresh.EVERY_TWO_MINUTES -> stringResource(R.string.prediction_refresh_2m)
    PredictionRefresh.EVERY_FIVE_MINUTES -> stringResource(R.string.prediction_refresh_5m)
    PredictionRefresh.MANUAL -> stringResource(R.string.prediction_refresh_manual)
}

/** Formats an hour-of-day (`0..23`) for prose and chart axes using [timeText]'s 12h/24h preference. */
internal fun formatHourLabel(hour: Int, timeText: TimeText): String {
    val clamped = hour.coerceIn(0, 23)
    val instant = LocalDate.of(2026, 1, 1)
        .atTime(LocalTime.of(clamped, 0))
        .atZone(timeText.zoneId)
        .toInstant()
    val raw = timeText.hourLabel(instant)
    return if (raw.all { it.isDigit() }) "$raw:00" else raw
}
