package dev.kosuke.routeline.ui

import android.content.Intent
import androidx.compose.animation.animateContentSize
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.AltRoute
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.PinDrop
import androidx.compose.material.icons.filled.QuestionMark
import androidx.compose.material.icons.filled.Schedule as ClockIcon
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.Arrival
import dev.kosuke.routeline.core.Arrivals
import dev.kosuke.routeline.core.PunctualityTable
import dev.kosuke.routeline.core.RouteStatus
import dev.kosuke.routeline.core.Schedule
import dev.kosuke.routeline.core.ServiceAlert
import dev.kosuke.routeline.core.ServiceStatus
import dev.kosuke.routeline.core.ServiceStatusBuilder
import dev.kosuke.routeline.core.TripPrediction
import dev.kosuke.routeline.core.VehicleSample
import dev.kosuke.routeline.map.MapOverlay
import dev.kosuke.routeline.map.MapOverlayData
import dev.kosuke.routeline.support.Preferences
import dev.kosuke.routeline.support.TimeText
import dev.kosuke.routeline.support.prettyHeadsign
import java.time.Instant
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val SILENT_SHOWN = 12

/** The service board: what is going wrong or right right now, without the map. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InfoScreen(
    serviceStatus: ServiceStatus?,
    alerts: List<ServiceAlert>,
    schedule: Schedule?,
    overlay: MapOverlay?,
    punctuality: PunctualityTable,
    predictions: List<TripPrediction>,
    vehicles: List<VehicleSample>,
    preferences: Preferences,
    updatedAt: Instant?,
    now: Instant,
    timeText: TimeText,
    showCloseButton: Boolean,
    onRefreshNow: () -> Unit,
    onShowDelays: (routeId: String?, late: Boolean, early: Boolean) -> Unit,
    onShowAlertOnMap: (ServiceAlert) -> Unit,
    onSelectStop: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hidden = preferences.hiddenRoutes
    val activeAlerts = alerts.filter { alert ->
        alert.isActive(now) && (alert.routeIds.isEmpty() || alert.routeIds.any { it !in hidden })
    }
    val upcomingAlerts = alerts.filter { it.isUpcoming(now) }
    val lateRoutes = serviceStatus?.routes?.count { it.lateBuses > 0 } ?: 0
    val earlyBuses = serviceStatus?.routes?.sumOf { it.earlyBuses } ?: 0
    val buses = serviceStatus?.busesOnRoad ?: vehicles.size
    val favorites = preferences.favoriteStops.mapNotNull { overlay?.stops?.get(it) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }
    val refresh: () -> Unit = {
        scope.launch {
            refreshing = true
            onRefreshNow()
            delay(400)
            refreshing = false
        }
    }
    val refreshLabel = stringResource(R.string.action_refresh)
    val large = LocalDensity.current.fontScale >= 1.5f
    // The summary, then the favourite stops under their heading, then the alerts.
    val alertsIndex = 1 + if (favorites.isEmpty()) 0 else favorites.size + 1

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 8.dp),
        ) {
            Text(
                text = stringResource(R.string.info_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .weight(1f)
                    .semantics {
                        heading()
                        // Pulling down cannot be done with a screen reader.
                        customActions = listOf(
                            CustomAccessibilityAction(refreshLabel) {
                                refresh()
                                true
                            },
                        )
                    },
            )
            if (showCloseButton) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_close))
                }
            }
        }
        HorizontalDivider()

        PullToRefreshBox(isRefreshing = refreshing, onRefresh = refresh, modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(key = "summary") {
                    Summary(
                        buses = buses,
                        updatedSeconds = updatedAt?.let { (now.epochSecond - it.epochSecond).coerceAtLeast(0).toInt() },
                        alerts = activeAlerts.size,
                        lateRoutes = lateRoutes,
                        earlyBuses = earlyBuses,
                        large = large,
                        onAlerts = { scope.launch { listState.animateScrollToItem(alertsIndex) } },
                        onLate = { onShowDelays(null, true, false) },
                        onEarly = { onShowDelays(null, false, true) },
                    )
                }

                if (favorites.isNotEmpty()) {
                    item(key = "my-stops-heading") { BoardHeading(stringResource(R.string.info_my_stops)) }
                    items(favorites, key = { "favorite-${it.id}" }) { stop ->
                        FavoriteStopRow(
                            stop = stop,
                            overlay = overlay,
                            schedule = schedule,
                            predictions = predictions,
                            vehicles = vehicles,
                            preferences = preferences,
                            now = now,
                            timeText = timeText,
                            onClick = { onSelectStop(stop.id) },
                        )
                    }
                }

                item(key = "alerts-heading") { BoardHeading(stringResource(R.string.info_detours_alerts)) }
                if (activeAlerts.isEmpty()) {
                    item(key = "alerts-none") { AllClear(stringResource(R.string.info_no_alerts)) }
                } else {
                    items(activeAlerts, key = { "alert-${it.id}" }) { alert ->
                        AlertCard(alert, overlay, preferences, onShowOnMap = { onShowAlertOnMap(alert) })
                    }
                }

                item(key = "delays-heading") { BoardHeading(stringResource(R.string.info_delays_now)) }
                if (serviceStatus != null) {
                    val rows = serviceStatus.routes.filter { it.routeId !in hidden }
                    if (rows.isEmpty()) {
                        item(key = "delays-none") { SheetNote(stringResource(R.string.info_no_buses_reporting)) }
                    } else if (rows.none { it.lateBuses > 0 }) {
                        item(key = "delays-on-time") { AllClear(stringResource(R.string.info_no_delays)) }
                    }
                    items(
                        rows.sortedByDescending { it.averageDelay ?: Double.NEGATIVE_INFINITY },
                        key = { "delay-${it.routeId}" },
                    ) { row ->
                        DelayRouteRow(
                            row = row,
                            overlay = overlay,
                            punctuality = punctuality,
                            preferences = preferences,
                            now = now,
                            timeText = timeText,
                            onClick = { onShowDelays(row.routeId, true, true) },
                        )
                    }
                } else {
                    item(key = "delays-loading") { SheetNote(stringResource(R.string.status_connecting)) }
                }

                item(key = "cancellations-heading") { BoardHeading(stringResource(R.string.info_cancellations)) }
                if (serviceStatus != null) {
                    if (serviceStatus.cancelledTrips.isEmpty() && serviceStatus.skippedStops == 0) {
                        item(key = "cancellations-none") { AllClear(stringResource(R.string.info_no_cancellations)) }
                    }
                    items(serviceStatus.cancelledTrips, key = { "cancelled-${it.entityId}" }) { trip ->
                        TripLine(
                            routeId = trip.routeId,
                            headsign = schedule?.trips?.get(trip.tripId)?.headsign.orEmpty().prettyHeadsign(),
                            detail = stringResource(R.string.info_cancelled),
                            detailColor = StatusColors.veryLate,
                            overlay = overlay,
                            preferences = preferences,
                        )
                    }
                    if (serviceStatus.skippedStops > 0) {
                        item(key = "skipped") {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.SkipNext, contentDescription = null, tint = StatusColors.late)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    pluralStringResource(
                                        R.plurals.info_skipped_count,
                                        serviceStatus.skippedStops,
                                        serviceStatus.skippedStops,
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = StatusColors.late,
                                )
                            }
                        }
                    }
                }

                val silent = serviceStatus?.silentTrips.orEmpty().filter { it.routeId !in hidden }
                if (silent.isNotEmpty()) {
                    item(key = "silent-heading") {
                        BoardHeading(stringResource(R.string.info_silent_trips, silent.size))
                    }
                    items(silent.take(SILENT_SHOWN), key = { "silent-${it.id}" }) { trip ->
                        TripLine(
                            routeId = trip.routeId,
                            headsign = trip.headsign.prettyHeadsign(),
                            detail = "${timeText.clock(trip.scheduledStart)}\u2013${timeText.clock(trip.scheduledEnd)}",
                            detailColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            overlay = overlay,
                            preferences = preferences,
                        )
                    }
                    if (silent.size > SILENT_SHOWN) {
                        item(key = "silent-more") {
                            SheetNote(stringResource(R.string.info_silent_more, silent.size - SILENT_SHOWN))
                        }
                    }
                }

                if (upcomingAlerts.isNotEmpty()) {
                    item(key = "upcoming-heading") { BoardHeading(stringResource(R.string.info_upcoming_alerts)) }
                    items(upcomingAlerts, key = { "upcoming-${it.id}" }) { alert ->
                        AlertCard(alert, overlay, preferences, onShowOnMap = { onShowAlertOnMap(alert) })
                    }
                }
            }
        }
    }
}

@Composable
private fun BoardHeading(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 10.dp).semantics { heading() },
    )
}

@Composable
private fun AllClear(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            Icons.Default.CheckCircle,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** How many buses are on the road, and three tiles that lead to what is behind their numbers. */
@Composable
private fun Summary(
    buses: Int,
    updatedSeconds: Int?,
    alerts: Int,
    lateRoutes: Int,
    earlyBuses: Int,
    large: Boolean,
    onAlerts: () -> Unit,
    onLate: () -> Unit,
    onEarly: () -> Unit,
) {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val count: @Composable () -> Unit = {
        Row {
            Text(buses.toString(), fontSize = 40.sp, fontWeight = FontWeight.Bold, modifier = Modifier.alignByBaseline())
            Spacer(Modifier.width(8.dp))
            Text(
                pluralStringResource(R.plurals.info_buses_on_road, buses),
                style = MaterialTheme.typography.bodyLarge,
                color = secondary,
                modifier = Modifier.alignByBaseline(),
            )
        }
    }
    val age: @Composable () -> Unit = {
        if (updatedSeconds != null) {
            Text(
                stringResource(R.string.info_updated, updatedSeconds),
                style = MaterialTheme.typography.labelSmall,
                color = secondary,
            )
        }
    }
    val tiles: @Composable (Modifier) -> Unit = { tile ->
        SummaryTile(
            Icons.Default.Warning, StatusColors.late, alerts, stringResource(R.string.info_tile_alerts), large, onAlerts, tile,
        )
        SummaryTile(
            Icons.Default.ClockIcon, StatusColors.veryLate, lateRoutes, stringResource(R.string.info_tile_routes_late), large,
            onLate, tile,
        )
        SummaryTile(
            Icons.Default.History, StatusColors.early, earlyBuses, stringResource(R.string.info_tile_buses_early), large,
            onEarly, tile,
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // With large text the age goes under the count instead of squeezing beside it.
        if (large) {
            Column {
                count()
                age()
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Box(modifier = Modifier.weight(1f)) { count() }
                age()
            }
        }
        // At large text sizes the tiles are full-width rows: a square cannot hold the symbol, the number and the caption.
        if (large) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { tiles(Modifier.fillMaxWidth()) }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                tiles(Modifier.weight(1f).aspectRatio(1f))
            }
        }
    }
}

@Composable
private fun SummaryTile(
    icon: ImageVector,
    tint: Color,
    number: Int,
    caption: String,
    large: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Nothing to see (no alerts, no late routes) is quiet grey rather than a warning colour.
    val color = if (number > 0) tint else MaterialTheme.colorScheme.onSurfaceVariant
    val figure = if (number > 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
    val spoken = "$number $caption"
    val content: @Composable () -> Unit = {
        Icon(icon, contentDescription = null, tint = color)
        Text(number.toString(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = figure)
        Text(
            caption,
            style = if (large) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = if (large) Int.MAX_VALUE else 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(color.copy(alpha = 0.12f))
            .clickable(enabled = number > 0, onClick = onClick)
            .clearAndSetSemantics { contentDescription = spoken }
            .padding(8.dp),
    ) {
        if (large) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) { content() }
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) { content() }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FavoriteStopRow(
    stop: MapOverlayData.StopInfo,
    overlay: MapOverlay?,
    schedule: Schedule?,
    predictions: List<TripPrediction>,
    vehicles: List<VehicleSample>,
    preferences: Preferences,
    now: Instant,
    timeText: TimeText,
    onClick: () -> Unit,
) {
    val arrivals = remember(stop.id, schedule, predictions, vehicles, preferences.hiddenRoutes, now) {
        schedule?.let {
            Arrivals.upcoming(
                schedule = it,
                stopId = stop.id,
                now = now,
                predictions = predictions,
                vehicles = vehicles,
                limit = 12,
            ).filter { arrival ->
                arrival.routeId !in preferences.hiddenRoutes && !arrival.isUnconfirmed(now) && !arrival.cancelled
            }.take(3)
        }.orEmpty()
    }
    // Two stops with the same name, one on each side of the street, can only be told apart by where their buses go.
    val toward = arrivals.map { it.headsign.prettyHeadsign() }.filter { it.isNotEmpty() }.distinct().joinToString(", ")
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {}
            .padding(vertical = 4.dp),
    ) {
        Text(stop.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        if (toward.isNotEmpty()) {
            Text(stringResource(R.string.info_to, toward), style = MaterialTheme.typography.labelSmall, color = secondary)
        }
        if (arrivals.isEmpty()) {
            Text(stringResource(R.string.info_no_buses_soon), style = MaterialTheme.typography.labelSmall, color = secondary)
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                for (arrival in arrivals) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        RouteBadge(routeId = arrival.routeId, overlay = overlay, palette = preferences.routePalette, compact = true)
                        Text(
                            localizedArrival(arrival, now, timeText),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        if (arrival.status == Arrival.Status.LIVE) {
                            val live = stringResource(R.string.label_live)
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(StatusColors.onTime)
                                    .semantics { contentDescription = live },
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AlertCard(alert: ServiceAlert, overlay: MapOverlay?, preferences: Preferences, onShowOnMap: () -> Unit) {
    var expanded by rememberSaveable(alert.id) { mutableStateOf(false) }
    val context = LocalContext.current
    val hasDetail = alert.detail.isNotBlank()
    val link = alert.url?.trim()?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
    val canShow = alert.routeIds.any { overlay?.routes?.containsKey(it) == true }

    Surface(shape = RoundedCornerShape(14.dp), tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.animateContentSize()) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (hasDetail) Modifier.clickable { expanded = !expanded } else Modifier)
                    .semantics(mergeDescendants = true) {}
                    .padding(12.dp),
            ) {
                Icon(alertIcon(alert.effect), contentDescription = null, tint = StatusColors.late)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                    Text(
                        text = alert.header.ifBlank { stringResource(R.string.service_alert_fallback) },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (alert.routeIds.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            for (routeId in alert.routeIds.distinct()) {
                                RouteBadge(routeId = routeId, overlay = overlay, palette = preferences.routePalette, compact = true)
                            }
                        }
                    }
                }
                if (hasDetail) {
                    Icon(
                        if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (expanded && hasDetail) {
                Text(
                    text = alert.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
                )
            }
            if ((expanded || !hasDetail) && (canShow || link != null)) {
                FlowRow(modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 4.dp)) {
                    if (canShow) {
                        TextButton(onClick = onShowOnMap) {
                            Icon(Icons.Default.Map, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.info_show_on_map))
                        }
                    }
                    if (link != null) {
                        TextButton(
                            onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, link.toUri())) } },
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.info_open_link))
                        }
                    }
                }
            }
        }
    }
}

private fun alertIcon(effect: String): ImageVector = when (effect) {
    "NO_SERVICE" -> Icons.Default.Block
    "REDUCED_SERVICE", "SIGNIFICANT_DELAYS" -> Icons.Default.ClockIcon
    "STOP_MOVED" -> Icons.Default.PinDrop
    else -> Icons.AutoMirrored.Filled.AltRoute
}

@Composable
private fun DelayRouteRow(
    row: RouteStatus,
    overlay: MapOverlay?,
    punctuality: PunctualityTable,
    preferences: Preferences,
    now: Instant,
    timeText: TimeText,
    onClick: () -> Unit,
) {
    val known = overlay?.routes?.containsKey(row.routeId) == true
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = known, onClick = onClick)
            .semantics(mergeDescendants = true) {}
            .padding(vertical = 4.dp),
    ) {
        if (known) {
            RouteBadge(routeId = row.routeId, overlay = overlay, palette = preferences.routePalette)
        } else {
            // Buses that report a position but no known route (for example in the garage or on a deadhead run).
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.width(34.dp).height(28.dp).clip(RoundedCornerShape(8.dp)).background(Color.Gray),
            ) {
                Icon(Icons.Default.QuestionMark, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                pluralStringResource(R.plurals.routes_buses_count, row.buses, row.buses),
                style = MaterialTheme.typography.bodyMedium,
            )
            val note = when {
                !known -> stringResource(R.string.info_not_on_route) to secondary
                row.measured == 0 -> stringResource(R.string.info_no_prediction) to secondary
                row.lateBuses > 0 ->
                    pluralStringResource(R.plurals.info_late_buses, row.lateBuses, row.lateBuses) to StatusColors.veryLate
                else -> null
            }
            if (note != null) Text(note.first, style = MaterialTheme.typography.labelSmall, color = note.second)
            if (row.earlyBuses > 0) {
                Text(
                    pluralStringResource(R.plurals.info_early_buses, row.earlyBuses, row.earlyBuses),
                    style = MaterialTheme.typography.labelSmall,
                    color = StatusColors.early,
                )
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            val average = row.averageDelay
            if (average != null) {
                Text(
                    localizedDelay(average.roundToInt()).orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = when {
                        average > ServiceStatusBuilder.LATE_THRESHOLD -> StatusColors.veryLate
                        average > 90.0 -> StatusColors.late
                        else -> secondary
                    },
                )
            }
            val usual = localizedDelay(punctuality.match(row.routeId, stop = null, at = now, zoneId = timeText.zoneId)?.cell?.p50)
            if (usual != null) {
                Text(stringResource(R.string.info_usual_p50, usual), style = MaterialTheme.typography.labelSmall, color = secondary)
            }
        }
    }
}

/** A trip as one line: its route, where it goes, and a word about it. */
@Composable
private fun TripLine(
    routeId: String,
    headsign: String,
    detail: String,
    detailColor: Color,
    overlay: MapOverlay?,
    preferences: Preferences,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
    ) {
        RouteBadge(routeId = routeId, overlay = overlay, palette = preferences.routePalette, compact = true)
        Text(headsign, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(detail, style = MaterialTheme.typography.labelMedium, color = detailColor)
    }
}
