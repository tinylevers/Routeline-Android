package dev.kosuke.routeline.ui

import android.content.Intent
import androidx.core.net.toUri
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.Arrival
import dev.kosuke.routeline.core.Arrivals
import dev.kosuke.routeline.core.PunctualityTable
import dev.kosuke.routeline.core.RouteStatus
import dev.kosuke.routeline.core.Schedule
import dev.kosuke.routeline.core.ServiceAlert
import dev.kosuke.routeline.core.ServiceStatus
import dev.kosuke.routeline.core.SilentTrip
import dev.kosuke.routeline.core.TripPrediction
import dev.kosuke.routeline.core.VehicleSample
import dev.kosuke.routeline.map.MapOverlay
import dev.kosuke.routeline.support.Preferences
import dev.kosuke.routeline.support.RoutePalette
import dev.kosuke.routeline.support.TimeText
import dev.kosuke.routeline.support.prettyHeadsign
import java.time.Instant
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Live Service Info board summarizing fleet health, favorite stop quick-board,
 * active/upcoming detours & alerts, current route delays, cancellations, and silent trips.
 */
@Composable
fun InfoScreen(
    statusPillText: String,
    serviceStatus: ServiceStatus?,
    alerts: List<ServiceAlert>,
    schedule: Schedule?,
    overlay: MapOverlay?,
    punctuality: PunctualityTable,
    predictions: List<TripPrediction>,
    vehicles: List<VehicleSample>,
    preferences: Preferences,
    now: Instant,
    timeText: TimeText,
    isDark: Boolean,
    showCloseButton: Boolean,
    onRefreshNow: () -> Unit,
    onFocusLateBuses: () -> Unit,
    onFocusEarlyBuses: () -> Unit,
    onFocusRouteDelays: (String) -> Unit,
    onShowAlertOnMap: (ServiceAlert) -> Unit,
    onSelectStop: (String) -> Unit,
    onSelectSilentTrip: (SilentTrip) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeAlerts = remember(alerts, now) { alerts.filter { it.isActive(now) } }
    val upcomingAlerts = remember(alerts, now) { alerts.filter { it.isUpcoming(now) } }
    val lateRoutesCount = serviceStatus?.routes?.count { it.lateBuses > 0 } ?: 0
    val totalEarlyBuses = serviceStatus?.routes?.sumOf { it.earlyBuses } ?: 0
    val busesOnRoad = serviceStatus?.busesOnRoad ?: vehicles.count { it.tripId.isNotBlank() }

    val favoriteStops = remember(preferences.favoriteStops, overlay) {
        preferences.favoriteStops.mapNotNull { overlay?.stops?.get(it) }.sortedBy { it.name }
    }

    val delayedRoutes = remember(serviceStatus) {
        serviceStatus?.routes
            ?.filter { it.lateBuses > 0 || it.earlyBuses > 0 || (it.averageDelay != null && abs(it.averageDelay!!) >= 60.0) }
            ?.sortedByDescending { it.averageDelay ?: Double.NEGATIVE_INFINITY }
            .orEmpty()
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Header
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Text(
                text = stringResource(R.string.info_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
            IconButton(onClick = onRefreshNow) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = stringResource(R.string.action_refresh),
                )
            }
            if (showCloseButton) {
                IconButton(onClick = onClose) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.action_close),
                    )
                }
            }
        }

        HorizontalDivider()

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            // 1. Summary card
            item(key = "summary") {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    ),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = pluralStringResource(R.plurals.info_buses_on_road, busesOnRoad, busesOnRoad),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = statusPillText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp, bottom = 12.dp),
                        )

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            SummaryTile(
                                count = activeAlerts.size,
                                label = stringResource(R.string.info_tile_alerts),
                                accentColor = if (activeAlerts.isNotEmpty()) Color(0xFFD97706) else MaterialTheme.colorScheme.primary,
                                onClick = {
                                    activeAlerts.firstOrNull()?.let(onShowAlertOnMap)
                                },
                                modifier = Modifier.weight(1f),
                            )
                            SummaryTile(
                                count = lateRoutesCount,
                                label = stringResource(R.string.info_tile_routes_late),
                                accentColor = if (lateRoutesCount > 0) Color(0xFFDC2626) else Color(0xFF16A34A),
                                onClick = onFocusLateBuses,
                                modifier = Modifier.weight(1f),
                            )
                            SummaryTile(
                                count = totalEarlyBuses,
                                label = stringResource(R.string.info_tile_buses_early),
                                accentColor = if (totalEarlyBuses > 0) Color(0xFF2563EB) else Color(0xFF16A34A),
                                onClick = onFocusEarlyBuses,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            // 2. My Stops quick board
            item(key = "my-stops-heading") {
                SectionHeading(text = stringResource(R.string.info_my_stops))
            }
            if (favoriteStops.isEmpty()) {
                item(key = "my-stops-empty") {
                    Text(
                        text = stringResource(R.string.info_my_stops_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(favoriteStops, key = { "fav-stop-${it.id}" }) { stop ->
                    val nextThree = remember(stop.id, schedule, predictions, vehicles, now) {
                        if (schedule == null) {
                            emptyList()
                        } else {
                            Arrivals.upcoming(
                                schedule = schedule,
                                stopId = stop.id,
                                now = now,
                                windowSeconds = 3L * 3_600L,
                                predictions = predictions,
                                vehicles = vehicles,
                                limit = 3,
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        tonalElevation = 2.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onSelectStop(stop.id) }
                            .semantics(mergeDescendants = true) {},
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = stop.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            if (nextThree.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.stop_no_departures),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                for (arr in nextThree) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 3.dp),
                                    ) {
                                        RouteBadge(
                                            routeId = arr.routeId,
                                            overlay = overlay,
                                            palette = preferences.routePalette,
                                            isDark = isDark,
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = arr.headsign.prettyHeadsign(),
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (arr.status == Arrival.Status.LIVE && !arr.cancelled) {
                                            Box(
                                                modifier = Modifier
                                                    .size(7.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(0xFF16A34A)),
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                        }
                                        Text(
                                            text = localizedArrival(arr, now, timeText),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (arr.status == Arrival.Status.LIVE) FontWeight.Bold else FontWeight.Normal,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. Detours & alerts
            item(key = "alerts-heading") {
                SectionHeading(text = stringResource(R.string.info_detours_alerts))
            }
            if (activeAlerts.isEmpty() && upcomingAlerts.isEmpty()) {
                item(key = "alerts-empty") {
                    Text(
                        text = stringResource(R.string.info_no_alerts),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(activeAlerts, key = { "active-alert-${it.id}" }) { alert ->
                    AlertCard(
                        alert = alert,
                        overlay = overlay,
                        palette = preferences.routePalette,
                        isDark = isDark,
                        isUpcoming = false,
                        onShowOnMap = { onShowAlertOnMap(alert) },
                    )
                }
                if (upcomingAlerts.isNotEmpty()) {
                    item(key = "upcoming-alerts-sub") {
                        Text(
                            text = stringResource(R.string.info_upcoming_alerts),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    items(upcomingAlerts, key = { "upcoming-alert-${it.id}" }) { alert ->
                        AlertCard(
                            alert = alert,
                            overlay = overlay,
                            palette = preferences.routePalette,
                            isDark = isDark,
                            isUpcoming = true,
                            onShowOnMap = { onShowAlertOnMap(alert) },
                        )
                    }
                }
            }

            // 4. Delays right now
            item(key = "delays-heading") {
                SectionHeading(text = stringResource(R.string.info_delays_now))
            }
            if (delayedRoutes.isEmpty()) {
                item(key = "delays-empty") {
                    Text(
                        text = stringResource(R.string.info_no_delays),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(delayedRoutes, key = { "delay-route-${it.routeId}" }) { row ->
                    DelayRouteRow(
                        row = row,
                        overlay = overlay,
                        punctuality = punctuality,
                        palette = preferences.routePalette,
                        isDark = isDark,
                        now = now,
                        zoneId = timeText.zoneId,
                        onClick = { onFocusRouteDelays(row.routeId) },
                    )
                }
            }

            // 5. Cancellations & skipped stops
            if (serviceStatus != null && (serviceStatus.cancelledTrips.isNotEmpty() || serviceStatus.skippedStops > 0)) {
                item(key = "cancellations-heading") {
                    SectionHeading(text = stringResource(R.string.info_cancellations))
                }
                item(key = "cancellations-summary") {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                        ) {
                            Text(
                                text = pluralStringResource(
                                R.plurals.info_cancelled_count,
                                serviceStatus.cancelledTrips.size,
                                serviceStatus.cancelledTrips.size,
                            ),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (serviceStatus.skippedStops > 0) {
                                Text(
                                    text = pluralStringResource(R.plurals.info_skipped_count, serviceStatus.skippedStops, serviceStatus.skippedStops),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            }

            // 6. Silent trips
            item(key = "silent-heading") {
                SectionHeading(text = stringResource(R.string.info_silent_trips))
            }
            val silentTrips = serviceStatus?.silentTrips.orEmpty()
            if (silentTrips.isEmpty()) {
                item(key = "silent-empty") {
                    Text(
                        text = stringResource(R.string.info_no_silent_trips),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(silentTrips.take(25), key = { "silent-${it.id}" }) { trip ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSelectSilentTrip(trip) }
                            .padding(vertical = 8.dp, horizontal = 6.dp)
                            .semantics(mergeDescendants = true) {},
                    ) {
                        RouteBadge(
                            routeId = trip.routeId,
                            overlay = overlay,
                            palette = preferences.routePalette,
                            isDark = isDark,
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = trip.headsign.prettyHeadsign(),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = timeText.clockRange(trip.scheduledStart, trip.scheduledEnd),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeading(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .padding(top = 4.dp)
            .semantics { heading() },
    )
}

@Composable
private fun SummaryTile(
    count: Int,
    label: String,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = count > 0, onClick = onClick)
            .semantics(mergeDescendants = true) {},
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
        ) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = accentColor,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AlertCard(
    alert: ServiceAlert,
    overlay: MapOverlay?,
    palette: RoutePalette,
    isDark: Boolean,
    isUpcoming: Boolean,
    onShowOnMap: () -> Unit,
) {
    var expanded by remember(alert.id) { mutableStateOf(false) }
    val context = LocalContext.current

    Surface(
        shape = RoundedCornerShape(14.dp),
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable { expanded = !expanded },
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = null,
                    tint = if (isUpcoming) MaterialTheme.colorScheme.primary else Color(0xFFD97706),
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = alert.header.ifBlank { alert.effect.ifBlank { stringResource(R.string.service_alert_fallback) } },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                )
            }

            if (alert.routeIds.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(top = 6.dp),
                ) {
                    for (rId in alert.routeIds.distinct()) {
                        RouteBadge(
                            routeId = rId,
                            overlay = overlay,
                            palette = palette,
                            isDark = isDark,
                        )
                    }
                }
            }

            if (expanded) {
                if (alert.detail.isNotBlank()) {
                    Text(
                        text = alert.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 8.dp),
                ) {
                    OutlinedButton(onClick = onShowOnMap) {
                        Icon(
                            imageVector = Icons.Default.Map,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = stringResource(R.string.info_show_on_map))
                    }
                    val safeUrl = alert.url?.trim()?.takeIf {
                        it.startsWith("https://") || it.startsWith("http://")
                    }
                    if (safeUrl != null) {
                        TextButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, safeUrl.toUri()))
                                }
                            },
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(text = stringResource(R.string.info_open_link))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DelayRouteRow(
    row: RouteStatus,
    overlay: MapOverlay?,
    punctuality: PunctualityTable,
    palette: RoutePalette,
    isDark: Boolean,
    now: Instant,
    zoneId: java.time.ZoneId,
    onClick: () -> Unit,
) {
    val avgSec = row.averageDelay?.roundToInt()
    val delayText = localizedDelay(avgSec) ?: pluralStringResource(R.plurals.routes_buses_count, row.buses, row.buses)
    val usualMatch = punctuality.match(row.routeId, stop = null, at = now, zoneId = zoneId)
    val usualText = usualMatch?.let { localizedDelay(it.cell.p50) }

    Surface(
        shape = RoundedCornerShape(12.dp),
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {},
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(12.dp),
        ) {
            RouteBadge(
                routeId = row.routeId,
                overlay = overlay,
                palette = palette,
                isDark = isDark,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = delayText,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = when {
                        (avgSec ?: 0) > 300 -> Color(0xFFDC2626)
                        (avgSec ?: 0) < -120 -> Color(0xFF2563EB)
                        else -> MaterialTheme.colorScheme.onSurface
                    },
                )
                if (usualText != null) {
                    Text(
                        text = stringResource(R.string.info_usual_p50, usualText),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                text = "${row.buses}",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
