package dev.kosuke.routeline.ui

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.DayType
import dev.kosuke.routeline.core.FleetCounts
import dev.kosuke.routeline.core.PunctualityTable
import dev.kosuke.routeline.core.Schedule
import dev.kosuke.routeline.core.ServiceDate
import dev.kosuke.routeline.core.ServiceOutlook
import dev.kosuke.routeline.core.ServiceStatusBuilder
import dev.kosuke.routeline.core.VehicleSample
import dev.kosuke.routeline.core.outlook
import dev.kosuke.routeline.map.MapOverlay
import dev.kosuke.routeline.map.MapOverlayData
import dev.kosuke.routeline.support.Preferences
import dev.kosuke.routeline.support.TimeText
import dev.kosuke.routeline.support.prettyHeadsign
import java.time.Instant
import kotlin.math.roundToInt

/**
 * Routes browser displaying Favorites & All routes with alert triangles, [FleetCounts],
 * [ServiceOutlook] schedule status, usual punctuality %, per-direction focus buttons,
 * favorite/watch toggles, map visibility switch, and Show all / Hide all overflow menu.
 */
@Composable
fun RoutesSheet(
    overlay: MapOverlay?,
    schedule: Schedule?,
    punctuality: PunctualityTable,
    vehicles: List<VehicleSample>,
    vehicleDelays: Map<String, Double>,
    alertRoutes: Set<String>,
    preferences: Preferences,
    now: Instant,
    timeText: TimeText,
    isDark: Boolean,
    onFocusRouteDirection: (routeId: String, directionId: Int?) -> Unit,
    onToggleFavoriteRoute: (String) -> Unit,
    onToggleWatchRoute: (String) -> Unit,
    onToggleHiddenRoute: (String) -> Unit,
    onShowAllRoutes: () -> Unit,
    onHideAllRoutes: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val allRoutes = overlay?.orderedRoutes.orEmpty()
    val favoriteRoutes = remember(allRoutes, preferences.favoriteRoutes) {
        allRoutes.filter { it.id in preferences.favoriteRoutes }
    }
    var overflowExpanded by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Text(
                text = stringResource(R.string.routes_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
            IconButton(onClick = { overflowExpanded = true }) {
                Icon(
                    imageVector = Icons.Default.MoreVert,
                    contentDescription = stringResource(R.string.action_more_options),
                )
            }
            DropdownMenu(
                expanded = overflowExpanded,
                onDismissRequest = { overflowExpanded = false },
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.routes_show_all)) },
                    onClick = {
                        overflowExpanded = false
                        onShowAllRoutes()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.routes_hide_all)) },
                    onClick = {
                        overflowExpanded = false
                        onHideAllRoutes()
                    },
                )
            }
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.action_close),
                )
            }
        }

        HorizontalDivider()

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (favoriteRoutes.isNotEmpty()) {
                item(key = "fav-routes-header") {
                    Text(
                        text = stringResource(R.string.routes_favorites),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.semantics { heading() },
                    )
                }
                items(favoriteRoutes, key = { "fav-route-${it.id}" }) { route ->
                    RouteCard(
                        route = route,
                        overlay = overlay,
                        schedule = schedule,
                        punctuality = punctuality,
                        vehicles = vehicles,
                        vehicleDelays = vehicleDelays,
                        isAlerted = route.id in alertRoutes,
                        isFavorite = true,
                        isWatched = route.id in preferences.watchedRoutes,
                        isVisible = route.id !in preferences.hiddenRoutes,
                        now = now,
                        timeText = timeText,
                        palette = preferences.routePalette,
                        isDark = isDark,
                        onFocusDirection = { dir -> onFocusRouteDirection(route.id, dir) },
                        onToggleFavorite = { onToggleFavoriteRoute(route.id) },
                        onToggleWatch = { onToggleWatchRoute(route.id) },
                        onToggleVisible = { onToggleHiddenRoute(route.id) },
                    )
                }
            }

            item(key = "all-routes-header") {
                Text(
                    text = stringResource(R.string.routes_all),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() },
                )
            }
            items(allRoutes, key = { "route-${it.id}" }) { route ->
                RouteCard(
                    route = route,
                    overlay = overlay,
                    schedule = schedule,
                    punctuality = punctuality,
                    vehicles = vehicles,
                    vehicleDelays = vehicleDelays,
                    isAlerted = route.id in alertRoutes,
                    isFavorite = route.id in preferences.favoriteRoutes,
                    isWatched = route.id in preferences.watchedRoutes,
                    isVisible = route.id !in preferences.hiddenRoutes,
                    now = now,
                    timeText = timeText,
                    palette = preferences.routePalette,
                    isDark = isDark,
                    onFocusDirection = { dir -> onFocusRouteDirection(route.id, dir) },
                    onToggleFavorite = { onToggleFavoriteRoute(route.id) },
                    onToggleWatch = { onToggleWatchRoute(route.id) },
                    onToggleVisible = { onToggleHiddenRoute(route.id) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RouteCard(
    route: MapOverlayData.RouteInfo,
    overlay: MapOverlay?,
    schedule: Schedule?,
    punctuality: PunctualityTable,
    vehicles: List<VehicleSample>,
    vehicleDelays: Map<String, Double>,
    isAlerted: Boolean,
    isFavorite: Boolean,
    isWatched: Boolean,
    isVisible: Boolean,
    now: Instant,
    timeText: TimeText,
    palette: dev.kosuke.routeline.support.RoutePalette,
    isDark: Boolean,
    onFocusDirection: (Int?) -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleWatch: () -> Unit,
    onToggleVisible: () -> Unit,
) {
    val minuteBucket = now.epochSecond / 60L
    val counts = remember(route.id, schedule, vehicles, vehicleDelays) {
        if (schedule == null) {
            FleetCounts()
        } else {
            ServiceStatusBuilder.fleetCounts(schedule, vehicles, vehicleDelays, routeId = route.id)
        }
    }
    val outlook = remember(route.id, schedule, minuteBucket) {
        schedule?.outlook(routeId = route.id, directionId = null, at = now)
    }
    val dayType = remember(minuteBucket, timeText.zoneId) {
        DayType.from(ServiceDate.from(now, timeText.zoneId), timeText.zoneId)
    }
    val usualPct = remember(route.id, punctuality, dayType) {
        punctuality.totals(route.id, stop = null, dayType = dayType)?.let {
            (it.onTimeShare * 100.0).roundToInt()
        }
    }
    val variants = overlay?.network?.variantsOf(route.id).orEmpty()

    Surface(
        shape = RoundedCornerShape(14.dp),
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                RouteBadge(
                    routeId = route.id,
                    overlay = overlay,
                    palette = palette,
                    isDark = isDark,
                )
                if (isAlerted) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = Color(0xFFD97706),
                        modifier = Modifier.size(16.dp),
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = route.longName.ifBlank { route.shortName },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (counts.total > 0) {
                            Text(
                                text = stringResource(R.string.routes_buses_count, counts.total),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (counts.late > 0) {
                                Text(
                                    text = stringResource(R.string.routes_late_count, counts.late),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFFDC2626),
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            if (counts.onTime > 0) {
                                Text(
                                    text = stringResource(R.string.routes_ok_count, counts.onTime),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFF16A34A),
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            if (counts.early > 0) {
                                Text(
                                    text = stringResource(R.string.routes_early_count, counts.early),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFF2563EB),
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        } else if (outlook != null && outlook.onRoadNow) {
                            Text(
                                text = stringResource(R.string.routes_scheduled_active),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else if (outlook != null && !outlook.onRoadNow) {
                            val reason = when {
                                outlook.today is ServiceOutlook.Today.None ->
                                    stringResource(R.string.routes_not_running_today)
                                outlook.nextStart != null ->
                                    stringResource(R.string.routes_next_trip_at, timeText.clock(outlook.nextStart!!))
                                else ->
                                    stringResource(R.string.routes_service_ended)
                            }
                            Text(
                                text = reason,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (usualPct != null) {
                            Text(
                                text = "\u00B7 ${stringResource(R.string.routes_usual_ontime, usualPct)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    if (variants.isEmpty()) {
                        OutlinedButton(
                            onClick = { onFocusDirection(null) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.focus_all_directions),
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    } else {
                        for (v in variants) {
                            val label = v.directionName.takeIf { it.isNotBlank() }
                                ?.let { localizedDirectionName(it) }
                                ?: v.headsigns.firstOrNull()?.prettyHeadsign()
                                ?: stringResource(R.string.direction_fallback, v.direction)
                            OutlinedButton(
                                onClick = { onFocusDirection(v.direction) },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onToggleFavorite) {
                        Icon(
                            imageVector = if (isFavorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                            contentDescription = stringResource(R.string.routes_favorite_toggle),
                            tint = if (isFavorite) Color(0xFFF59E0B) else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onToggleWatch) {
                        Icon(
                            imageVector = if (isWatched) Icons.Filled.Notifications else Icons.Filled.NotificationsNone,
                            contentDescription = stringResource(R.string.routes_watch_toggle),
                            tint = if (isWatched) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val visibleToggleDesc = stringResource(R.string.routes_visible_toggle)
                    Switch(
                        checked = isVisible,
                        onCheckedChange = { onToggleVisible() },
                        modifier = Modifier.semantics { contentDescription = visibleToggleDesc },
                    )
                }
            }
        }
    }
}
