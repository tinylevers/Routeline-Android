package dev.kosuke.routeline.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.Arrival
import dev.kosuke.routeline.core.Arrivals
import dev.kosuke.routeline.core.Schedule
import dev.kosuke.routeline.core.ScheduledDeparture
import dev.kosuke.routeline.core.ServiceDate
import dev.kosuke.routeline.core.TripPrediction
import dev.kosuke.routeline.core.VehicleSample
import dev.kosuke.routeline.map.MapOverlay
import dev.kosuke.routeline.support.DelayMark
import dev.kosuke.routeline.support.RoutePalette
import dev.kosuke.routeline.support.TimeText
import dev.kosuke.routeline.support.prettyHeadsign
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private data class TimetableEntry(
    val departure: ScheduledDeparture,
    val delayMark: DelayMark?,
    val liveArrival: Arrival?,
)

/**
 * Full 7-day stop timetable with day picker, route filter, hourly grouping, and inline
 * live `+3` / `−2` delay marks.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TimetableView(
    stopId: String,
    routesAtStop: List<String>,
    schedule: Schedule,
    overlay: MapOverlay?,
    predictions: List<TripPrediction>,
    vehicles: List<VehicleSample>,
    now: Instant,
    timeText: TimeText,
    palette: RoutePalette,
    isDark: Boolean,
    onBackToLive: () -> Unit,
    onSelectEntry: (ScheduledDeparture, Arrival?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val today = remember(now, schedule.timeZone) {
        ServiceDate.from(now, schedule.timeZone)
    }
    val days = remember(today, schedule.timeZone) {
        (0 until 7).map { offset -> today.adding(offset, schedule.timeZone) }
    }
    var selectedDayIndex by rememberSaveable(stopId) { mutableIntStateOf(0) }
    var selectedRouteId by rememberSaveable(stopId) { mutableStateOf<String?>(null) }

    val selectedDate = days[selectedDayIndex.coerceIn(0, days.lastIndex)]
    val dayFmt = remember { DateTimeFormatter.ofPattern("EEE M/d", Locale.getDefault()) }

    val liveMap = remember(stopId, schedule, predictions, vehicles, now) {
        Arrivals.upcoming(
            schedule = schedule,
            stopId = stopId,
            now = now,
            windowSeconds = 12L * 3_600L,
            predictions = predictions,
            vehicles = vehicles,
            limit = 200,
            earlierSeconds = 2L * 3_600L,
        ).associateBy { "${it.tripId}@${it.serviceDate.value}#${it.sequence}" }
    }

    val entriesByHour = remember(stopId, selectedDate, selectedRouteId, schedule, liveMap) {
        val start = selectedDate.timeOrigin(schedule.timeZone)
        val end = start.plusSeconds(30L * 3_600L)
        val raw = schedule.scheduledDepartures(stopId, start, end)
            .filter { dep ->
                dep.serviceDate == selectedDate &&
                    (selectedRouteId == null || dep.routeId == selectedRouteId)
            }
            .map { dep ->
                val key = "${dep.tripId}@${dep.serviceDate.value}#${dep.sequence}"
                val live = liveMap[key]
                val mark = live?.delay?.let { TimeText.delayMark(it) }
                TimetableEntry(departure = dep, delayMark = mark, liveArrival = live)
            }
        raw.groupBy { entry ->
            val zdt = entry.departure.time.atZone(schedule.timeZone)
            val dayOffset = ChronoUnit.DAYS.between(selectedDate.toLocalDate(), zdt.toLocalDate()).toInt() * 24
            dayOffset + zdt.hour
        }.toSortedMap()
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Top bar with Back to Live board
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
        ) {
            TextButton(onClick = onBackToLive) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = null,
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(text = stringResource(R.string.timetable_back_to_live))
            }
        }

        // 7-day picker
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            items(days.size) { idx ->
                val date = days[idx]
                val label = date.toLocalDate().format(dayFmt)
                FilterChip(
                    selected = selectedDayIndex == idx,
                    onClick = { selectedDayIndex = idx },
                    label = { Text(text = label) },
                )
            }
        }

        // Route filter chips
        if (routesAtStop.size > 1) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                item {
                    FilterChip(
                        selected = selectedRouteId == null,
                        onClick = { selectedRouteId = null },
                        label = { Text(text = stringResource(R.string.timetable_all_routes)) },
                    )
                }
                items(routesAtStop) { routeId ->
                    val shortName = overlay?.routes?.get(routeId)?.shortName ?: routeId
                    FilterChip(
                        selected = selectedRouteId == routeId,
                        onClick = {
                            selectedRouteId = if (selectedRouteId == routeId) null else routeId
                        },
                        label = { Text(text = shortName, fontWeight = FontWeight.Bold) },
                    )
                }
            }
        }

        HorizontalDivider(modifier = Modifier.padding(top = 4.dp))

        if (entriesByHour.isEmpty()) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(32.dp),
            ) {
                Text(
                    text = stringResource(R.string.timetable_no_trips),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 24.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                for ((_, hourEntries) in entriesByHour) {
                    val sampleInstant = hourEntries.first().departure.time
                    val hourTitle = timeText.hourLabel(sampleInstant)
                    item(key = "hour-$hourTitle-${sampleInstant.epochSecond}") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.Top,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = hourTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .width(64.dp)
                                        .padding(top = 4.dp),
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    for (entry in hourEntries) {
                                        val dep = entry.departure
                                        val minText = timeText.minuteLabel(dep.time)
                                        val mark = entry.delayMark
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                                                .clickable { onSelectEntry(dep, entry.liveArrival) }
                                                .padding(horizontal = 8.dp, vertical = 4.dp),
                                        ) {
                                            if (selectedRouteId == null && routesAtStop.size > 1) {
                                                RouteBadge(
                                                    routeId = dep.routeId,
                                                    overlay = overlay,
                                                    palette = palette,
                                                    isDark = isDark,
                                                )
                                            }
                                            Text(
                                                text = ":$minText",
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                            if (mark != null) {
                                                val markColor = if (mark.minutes > 0) {
                                                    Color(0xFFDC2626)
                                                } else {
                                                    Color(0xFF2563EB)
                                                }
                                                Text(
                                                    text = mark.text,
                                                    color = markColor,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                )
                                            }
                                            Text(
                                                text = dep.headsign.prettyHeadsign(),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                        )
                    }
                }
            }
        }
    }
}
