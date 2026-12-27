package dev.kosuke.routeline.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ForkRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.NextTrip
import dev.kosuke.routeline.core.Schedule
import dev.kosuke.routeline.core.ServiceAlert
import dev.kosuke.routeline.core.TripStopEta
import dev.kosuke.routeline.core.VehicleSample
import dev.kosuke.routeline.map.MapOverlay
import dev.kosuke.routeline.support.Preferences
import dev.kosuke.routeline.support.TimeText
import dev.kosuke.routeline.support.prettyHeadsign
import kotlinx.coroutines.delay
import java.time.Instant
import kotlin.math.roundToInt

/** One bus: where it is going next and when it gets there. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BusSheet(
    vehicle: VehicleSample?,
    schedule: Schedule?,
    overlay: MapOverlay?,
    delaySeconds: Double?,
    nextTrip: NextTrip?,
    isOffRoute: Boolean,
    alerts: List<ServiceAlert>,
    tripStops: List<TripStopEta>,
    returnToStopId: String?,
    timeText: TimeText,
    preferences: Preferences,
    onBackToStop: (String) -> Unit,
    onSelectStop: (String) -> Unit,
    onMinimize: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // The bus can drop out of the feed while its sheet is open.
    if (vehicle == null) {
        UnavailableNotice(stringResource(R.string.bus_gone_title), onClose, modifier)
        return
    }
    val trip = vehicle.tripId.takeIf { it.isNotEmpty() }?.let { schedule?.trips?.get(it) }
    val onTrip = vehicle.tripId.isNotEmpty()
    val routeId = trip?.routeId ?: vehicle.routeId
    val delay = delaySeconds?.takeIf { it.isFinite() }?.roundToInt()
    val large = LocalDensity.current.fontScale >= 1.5f
    val detail = DelayDetail(preferences.showDelayDetails, preferences.showScheduledTimes)
    val summary = nextTrip?.let { nextTripSummary(it, overlay, timeText) }

    val listState = rememberLazyListState()
    val offRouteRows = if (isOffRoute) 1 + alerts.size else 0
    // The list starts on the last stop passed, so that the next one is near the top.
    LaunchedEffect(vehicle.id, vehicle.tripId, tripStops.isNotEmpty()) {
        if (tripStops.isNotEmpty()) listState.scrollToItem(offRouteRows + anchorStopIndex(tripStops))
    }

    val badge: @Composable () -> Unit = {
        if (onTrip) {
            RouteBadge(routeId = routeId, overlay = overlay, palette = preferences.routePalette)
        } else {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .defaultMinSize(minWidth = 34.dp, minHeight = 28.dp)
                    .background(StatusColors.late, RoundedCornerShape(8.dp)),
            ) {
                Text("!", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
        }
    }
    val titles: @Composable (Modifier) -> Unit = { column ->
        Column(modifier = column, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = if (onTrip) trip?.headsign.orEmpty().prettyHeadsign() else stringResource(R.string.bus_idle_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = if (large) 4 else 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.bus_id_format, vehicle.vehicleId.ifBlank { vehicle.label }),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                vehicle.timestamp?.let { PositionAge(it) }
            }
            // How far this bus is from its timetable right now.
            val delayLabel = localizedDelay(delay)
            if (delayLabel != null) {
                val color = StatusColors.delay(delay) ?: MaterialTheme.colorScheme.onSurfaceVariant
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Sensors, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(delayLabel, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = color)
                }
            }
            if (onTrip && summary != null) {
                Text(
                    text = stringResource(R.string.bus_next_trip, summary),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    val buttons: @Composable () -> Unit = {
        Row {
            IconButton(onClick = onMinimize) {
                Icon(Icons.Default.KeyboardArrowDown, contentDescription = stringResource(R.string.action_minimize))
            }
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_close))
            }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
            // With large text the badge and the buttons share a row, and the name and the details have the whole width.
            if (large) {
                Row(verticalAlignment = Alignment.Top) {
                    badge()
                    Spacer(Modifier.weight(1f))
                    buttons()
                }
                titles(Modifier)
            } else {
                Row(verticalAlignment = Alignment.Top) {
                    badge()
                    Spacer(Modifier.width(12.dp))
                    titles(Modifier.weight(1f))
                    buttons()
                }
            }
            if (returnToStopId != null) {
                BackToStopButton(overlay?.stops?.get(returnToStopId)?.name) { onBackToStop(returnToStopId) }
            }
        }

        HorizontalDivider()

        LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 24.dp), modifier = Modifier.fillMaxSize()) {
            if (isOffRoute) {
                item(key = "off-route-notice") {
                    NoticeRow(Icons.Default.ForkRight, stringResource(R.string.bus_off_route_notice), StatusColors.late)
                }
                itemsIndexed(alerts, key = { _, alert -> "bus-alert-${alert.id}" }) { _, alert -> AlertRow(alert) }
            }
            if (!onTrip) {
                // A bus with no trip in the feed. If the trip updates already give it one, it is waiting for it, often at
                // a terminal about to go the other way.
                item(key = "idle-notice") {
                    if (summary != null) {
                        NoticeRow(
                            Icons.Default.Schedule,
                            stringResource(R.string.bus_waiting_to_start, summary),
                            MaterialTheme.colorScheme.onSurface,
                        )
                        SheetNote(stringResource(R.string.bus_waiting_note))
                    } else {
                        NoticeRow(Icons.Default.ErrorOutline, stringResource(R.string.bus_idle_notice), StatusColors.late)
                    }
                }
            } else if (tripStops.isEmpty()) {
                item(key = "no-stops") { SheetNote(stringResource(R.string.bus_no_stops)) }
            }
            // Every stop to the terminal; the ones the bus has passed are grey.
            itemsIndexed(tripStops, key = { _, stop -> "stop-${stop.sequence}" }) { _, eta ->
                TripStopRow(
                    eta = eta,
                    stopName = overlay?.stops?.get(eta.stopId)?.name ?: eta.stopId,
                    detail = detail,
                    timeText = timeText,
                    onClick = { onSelectStop(eta.stopId) },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            }
        }
    }
}

/** "B Fitchburg/Caddis · Southbound · 3:08 PM @ Capitol Square". */
@Composable
private fun nextTripSummary(next: NextTrip, overlay: MapOverlay?, timeText: TimeText): String {
    val route = overlay?.routes?.get(next.routeId)?.shortName ?: next.routeId
    val stop = overlay?.stops?.get(next.firstStopId)?.name
    val departure = timeText.clock(next.departure)
    return listOfNotNull(
        "$route ${next.headsign.prettyHeadsign()}",
        next.directionName.takeIf { it.isNotEmpty() }?.let { localizedDirectionName(it) },
        if (stop != null) "$departure @ $stop" else departure,
    ).joinToString(" \u00B7 ")
}

@Composable
private fun NoticeRow(icon: ImageVector, text: String, color: Color) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .semantics(mergeDescendants = true) {},
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = color)
    }
}

/** How old the bus's position is, counting up every second while the sheet is open. */
@Composable
private fun PositionAge(timestamp: Instant) {
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(timestamp) {
        while (true) {
            now = Instant.now()
            delay(1_000L)
        }
    }
    val seconds = (now.epochSecond - timestamp.epochSecond).coerceAtLeast(0L).toInt()
    Text(
        text = "\u00B7 " + stringResource(R.string.bus_age_seconds_ago, seconds),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
