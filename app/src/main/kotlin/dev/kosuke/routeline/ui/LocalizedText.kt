package dev.kosuke.routeline.ui

import dev.kosuke.routeline.support.LiveStatusText
import java.time.format.DateTimeFormatter
import dev.kosuke.routeline.core.ServiceOutlook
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

/** The words of the status line, as [LiveStatusText] decides them. */
@Composable
internal fun localizedStatusLine(line: LiveStatusText.Line): String = when (line) {
    LiveStatusText.Line.Offline -> stringResource(R.string.status_offline)
    is LiveStatusText.Line.OfflineAged -> stringResource(R.string.status_offline_age, line.seconds)
    LiveStatusText.Line.Connecting -> stringResource(R.string.status_connecting)
    LiveStatusText.Line.NoBuses -> stringResource(R.string.status_no_buses)
    LiveStatusText.Line.NotAnswering -> stringResource(R.string.status_feed_error)
    is LiveStatusText.Line.Failing -> stringResource(R.string.status_feed_error_age, line.seconds)
    is LiveStatusText.Line.Delayed -> stringResource(R.string.status_feed_delayed, line.seconds)
    is LiveStatusText.Line.Live ->
        pluralStringResource(R.plurals.status_buses_age, line.buses, line.buses, line.seconds)
}

/** Localized schedule adherence text (`On time`, `3 min late`, `2 min early`). */
@Composable
internal fun localizedDelay(seconds: Int?): String? {
    if (seconds == null) return null
    val mins = TimeText.delayMinutes(seconds)
    return when {
        mins == 0 -> stringResource(R.string.delay_on_time)
        seconds > 0 -> stringResource(R.string.delay_min_late, mins)
        else -> stringResource(R.string.delay_min_early, mins)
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
    if (arrival.skipped) return stringResource(R.string.arrival_not_stopping)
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

/** "3–6 min" for a bus expected within that range, or `null` when the range is too narrow to add anything. */
@Composable
internal fun localizedMinuteRange(
    earliest: Instant,
    latest: Instant,
    from: Instant,
): String? {
    val low = maxOf(0, floor((earliest.epochSecond - from.epochSecond) / 60.0).toInt())
    val high = maxOf(0, ceil((latest.epochSecond - from.epochSecond) / 60.0).toInt())
    return if (high - low < 2) null else stringResource(R.string.arrival_min_range, low, high)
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

/** Why a route shows no buses: not an error, but one of a few ordinary reasons. */
@Composable
internal fun localizedNoBuses(outlook: ServiceOutlook?, now: Instant, timeText: TimeText): String {
    if (outlook == null) return stringResource(R.string.routes_no_buses_now)
    // "14:20" for later today, "Mon 6:10" for another day.
    val next = outlook.nextStart?.let { start ->
        val day = start.atZone(timeText.zoneId).toLocalDate()
        val clock = timeText.clock(start)
        if (day == now.atZone(timeText.zoneId).toLocalDate()) {
            clock
        } else {
            "${day.format(DateTimeFormatter.ofPattern("EEE"))} $clock"
        }
    }?.let { stringResource(R.string.routes_next_at, it) }
    return when (val today = outlook.today) {
        is ServiceOutlook.Today.None ->
            listOfNotNull(stringResource(R.string.routes_not_running_today), next).joinToString(" \u00B7 ")
        is ServiceOutlook.Today.Runs -> if (outlook.onRoadNow) {
            stringResource(R.string.routes_not_reporting)
        } else {
            listOfNotNull(
                stringResource(R.string.routes_no_buses_now),
                if (outlook.isInfrequent) pluralStringResource(R.plurals.routes_only_trips, today.trips, today.trips) else null,
                next,
            ).joinToString(" \u00B7 ")
        }
    }
}
