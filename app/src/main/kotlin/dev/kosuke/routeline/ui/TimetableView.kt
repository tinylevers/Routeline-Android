package dev.kosuke.routeline.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.Arrival
import dev.kosuke.routeline.core.Arrivals
import dev.kosuke.routeline.core.Schedule
import dev.kosuke.routeline.core.ScheduledDeparture
import dev.kosuke.routeline.core.TripPrediction
import dev.kosuke.routeline.core.VehicleSample
import dev.kosuke.routeline.map.MapOverlay
import dev.kosuke.routeline.support.DelayMark
import dev.kosuke.routeline.support.RoutePalette
import dev.kosuke.routeline.support.TimeText
import dev.kosuke.routeline.support.prettyHeadsign
import java.time.Instant
import java.time.format.DateTimeFormatter

private data class TimetableEntry(
    val departure: ScheduledDeparture,
    val delayMark: DelayMark?,
    val liveArrival: Arrival?,
)

/** One route and destination of the day, as the hours and minutes of its buses. */
private data class TimetableGroup(
    val routeId: String,
    val headsign: String,
    val direction: String,
    val hours: List<Pair<String, List<TimetableEntry>>>,
)

/**
 * The full day's timetable for a stop: one block per route and destination, hours down the side and minutes across. A bus
 * that is being tracked has its delay beside its minute, so that the timetable's own time is never replaced.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TimetableView(
    stopId: String,
    schedule: Schedule,
    overlay: MapOverlay?,
    predictions: List<TripPrediction>,
    vehicles: List<VehicleSample>,
    now: Instant,
    timeText: TimeText,
    palette: RoutePalette,
    hiddenRoutes: Set<String>,
    showDelays: Boolean,
    onBackToLive: () -> Unit,
    onSelectEntry: (ScheduledDeparture, Arrival?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val zone = schedule.timeZone
    val today = remember(now, zone) { now.atZone(zone).toLocalDate() }
    var selectedDay by rememberSaveable(stopId) { mutableIntStateOf(0) }
    var selectedRoute by rememberSaveable(stopId) { mutableStateOf<String?>(null) }

    val locale = LocalConfiguration.current.locales[0]
    val dayFormat = remember(locale) {
        DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(locale, "EEEMMMd"), locale)
    }
    val todayLabel = stringResource(R.string.timetable_today)
    val tomorrowLabel = stringResource(R.string.timetable_tomorrow)
    val days = (0..6).map { offset ->
        offset to when (offset) {
            0 -> todayLabel
            1 -> tomorrowLabel
            else -> today.plusDays(offset.toLong()).format(dayFormat)
        }
    }

    // A calendar day, as the iOS app lists it: the buses after midnight belong to the day they leave on.
    val dayDepartures = remember(stopId, today, selectedDay, schedule, hiddenRoutes) {
        val date = today.plusDays(selectedDay.toLong())
        val start = date.atStartOfDay(zone).toInstant()
        val end = date.plusDays(1).atStartOfDay(zone).toInstant().minusSeconds(1)
        schedule.scheduledDepartures(stopId, start, end).filter { it.routeId !in hiddenRoutes }
    }
    val routeIds = dayDepartures.map { it.routeId }.distinct().sortedWith(routeOrder(overlay))

    val liveMap = remember(stopId, schedule, predictions, vehicles, now, selectedDay, showDelays) {
        if (selectedDay != 0 || !showDelays) {
            emptyMap()
        } else {
            Arrivals.upcoming(
                schedule = schedule,
                stopId = stopId,
                now = now,
                windowSeconds = 8L * 3_600L,
                predictions = predictions,
                vehicles = vehicles,
                limit = 500,
            ).associateBy { "${it.tripId}@${it.serviceDate.value}#${it.sequence}" }
        }
    }

    val groups = remember(dayDepartures, selectedRoute, liveMap, timeText, overlay) {
        dayDepartures
            .filter { selectedRoute == null || it.routeId == selectedRoute }
            .groupBy { it.routeId to it.headsign }
            .entries
            .sortedWith(compareBy(routeOrder(overlay)) { it: Map.Entry<Pair<String, String>, List<ScheduledDeparture>> -> it.key.first }
                .thenBy { it.key.second })
            .map { (key, departures) ->
                TimetableGroup(
                    routeId = key.first,
                    headsign = key.second,
                    direction = schedule.trips[departures.first().tripId]?.directionName.orEmpty(),
                    hours = departures.sortedBy { it.time }
                        .map { departure ->
                            val live = liveMap["${departure.tripId}@${departure.serviceDate.value}#${departure.sequence}"]
                            TimetableEntry(departure, live?.delay?.let { TimeText.delayMark(it) }, live)
                        }
                        .groupBy { timeText.hourLabel(it.departure.time) }
                        .toList(),
                )
            }
    }

    Column(modifier = modifier.fillMaxSize()) {
        TextButton(onClick = onBackToLive, modifier = Modifier.padding(horizontal = 8.dp)) {
            Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
            Spacer(modifier = Modifier.width(4.dp))
            Text(text = stringResource(R.string.timetable_back_to_live))
        }
        HorizontalDivider()

        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "pickers") {
                SettingPickerRow(stringResource(R.string.timetable_day), days, selectedDay) { selectedDay = it }
                if (routeIds.size > 1) {
                    val all = stringResource(R.string.timetable_all_routes)
                    val options = listOf<Pair<String?, String>>(null to all) + routeIds.map { id ->
                        id to stringResource(R.string.timetable_route, overlay?.routes?.get(id)?.shortName ?: id)
                    }
                    SettingPickerRow(stringResource(R.string.timetable_route_label), options, selectedRoute) { selectedRoute = it }
                }
                if (groups.isEmpty()) {
                    Text(
                        text = stringResource(R.string.timetable_no_trips),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                }
            }
            for (group in groups) {
                item(key = "head-${group.routeId}-${group.headsign}") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 4.dp).semantics(mergeDescendants = true) {
                            heading()
                        },
                    ) {
                        RouteBadge(routeId = group.routeId, overlay = overlay, palette = palette, compact = true)
                        Text(
                            text = group.headsign.prettyHeadsign(),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (group.direction.isNotBlank()) {
                            Text(
                                text = localizedDirectionName(group.direction),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                items(group.hours, key = { "${group.routeId}-${group.headsign}-${it.first}" }) { (hour, entries) ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = hour,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.End,
                            modifier = Modifier.widthIn(min = 56.dp).padding(top = 10.dp),
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.weight(1f)) {
                            for (entry in entries) Minute(entry, timeText, onSelectEntry)
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                }
            }
        }
    }
}

/** One bus: its minute, and how far it is from the timetable while it is being tracked. */
@Composable
private fun Minute(entry: TimetableEntry, timeText: TimeText, onSelect: (ScheduledDeparture, Arrival?) -> Unit) {
    val mark = entry.delayMark
    Row(
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable { onSelect(entry.departure, entry.liveArrival) }
            .widthIn(min = 36.dp)
            .padding(horizontal = 6.dp, vertical = 8.dp),
    ) {
        Text(text = timeText.minuteLabel(entry.departure.time), style = MaterialTheme.typography.bodyLarge)
        if (mark != null) {
            Text(
                text = mark.text,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = when {
                    mark.minutes >= 5 -> StatusColors.veryLate
                    mark.minutes > 0 -> StatusColors.late
                    else -> StatusColors.early
                },
            )
        }
    }
}

private fun routeOrder(overlay: MapOverlay?): Comparator<String> =
    compareBy<String> { overlay?.routes?.get(it)?.sortOrder ?: Int.MAX_VALUE }.thenBy { it }
