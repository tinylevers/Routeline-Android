package dev.kosuke.routeline.ui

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.FleetCounts
import dev.kosuke.routeline.core.PunctualityTable
import dev.kosuke.routeline.core.RouteVariant
import dev.kosuke.routeline.core.Schedule
import dev.kosuke.routeline.core.ServiceStatusBuilder
import dev.kosuke.routeline.core.VehicleSample
import dev.kosuke.routeline.core.outlook
import dev.kosuke.routeline.map.MapFocus
import dev.kosuke.routeline.map.MapOverlay
import dev.kosuke.routeline.map.MapOverlayData
import dev.kosuke.routeline.support.Preferences
import dev.kosuke.routeline.support.TimeText
import dev.kosuke.routeline.support.prettyHeadsign
import java.time.Instant
import kotlin.math.roundToInt

private val AlertOrange = Color(0xFFEA580C)
private val FocusBlue = Color(0xFF2563EB)

/** All routes: look at one on its own, hide the ones you never use, and keep favourites at the top. */
@Composable
fun RoutesSheet(
    overlay: MapOverlay?,
    schedule: Schedule?,
    punctuality: PunctualityTable,
    vehicles: List<VehicleSample>,
    vehicleDelays: Map<String, Double>,
    alertRoutes: Set<String>,
    preferences: Preferences,
    focus: MapFocus,
    now: Instant,
    timeText: TimeText,
    onFocusRouteDirection: (routeId: String, directionId: Int?) -> Unit,
    onToggleFavoriteRoute: (String) -> Unit,
    onToggleHiddenRoute: (String) -> Unit,
    onShowAllRoutes: () -> Unit,
    onHideAllRoutes: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val allRoutes = overlay?.orderedRoutes.orEmpty()
    val favorites = allRoutes.filter { it.id in preferences.favoriteRoutes }
    var menu by remember { mutableStateOf(false) }

    val row: @Composable (MapOverlayData.RouteInfo) -> Unit = { route ->
        RouteRow(
            route = route,
            overlay = overlay,
            schedule = schedule,
            punctuality = punctuality,
            vehicles = vehicles,
            vehicleDelays = vehicleDelays,
            isAlerted = route.id in alertRoutes,
            preferences = preferences,
            focus = focus,
            now = now,
            timeText = timeText,
            onFocus = { direction ->
                // Looking at a hidden route shows it again.
                if (route.id in preferences.hiddenRoutes) onToggleHiddenRoute(route.id)
                onFocusRouteDirection(route.id, direction)
            },
            onToggleFavorite = { onToggleFavoriteRoute(route.id) },
            onToggleShown = { onToggleHiddenRoute(route.id) },
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
        ) {
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.action_more_options))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.routes_show_all)) },
                        onClick = {
                            menu = false
                            onShowAllRoutes()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.routes_hide_all)) },
                        onClick = {
                            menu = false
                            onHideAllRoutes()
                        },
                    )
                }
            }
            Text(
                text = stringResource(R.string.routes_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_close))
            }
        }
        HorizontalDivider()

        LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), modifier = Modifier.fillMaxSize()) {
            if (favorites.isNotEmpty()) {
                item(key = "favorites-header") { RoutesHeading(stringResource(R.string.routes_favorites)) }
                items(favorites, key = { "favorite-${it.id}" }) { row(it) }
            }
            item(key = "all-header") { RoutesHeading(stringResource(R.string.routes_all)) }
            items(allRoutes, key = { "route-${it.id}" }) { row(it) }
        }
    }
}

@Composable
private fun RoutesHeading(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 10.dp, bottom = 4.dp).semantics { heading() },
    )
}

/** A route: a line that shows both directions, and one line per direction (they often use different streets). */
@Composable
private fun RouteRow(
    route: MapOverlayData.RouteInfo,
    overlay: MapOverlay?,
    schedule: Schedule?,
    punctuality: PunctualityTable,
    vehicles: List<VehicleSample>,
    vehicleDelays: Map<String, Double>,
    isAlerted: Boolean,
    preferences: Preferences,
    focus: MapFocus,
    now: Instant,
    timeText: TimeText,
    onFocus: (Int?) -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleShown: () -> Unit,
) {
    val hidden = route.id in preferences.hiddenRoutes
    val focused = focus.routes == listOf(route.id)
    val large = LocalDensity.current.fontScale >= 1.5f
    val variants = overlay?.network?.variantsOf(route.id).orEmpty()
    val favorite = route.id in preferences.favoriteRoutes
    val shownLabel = stringResource(R.string.routes_show_on_map, route.shortName)

    val controls: @Composable () -> Unit = {
        IconButton(onClick = onToggleFavorite) {
            Icon(
                imageVector = if (favorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                contentDescription = stringResource(if (favorite) R.string.favorite_remove else R.string.favorite_add),
                tint = if (favorite) Color(0xFFF59E0B) else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = !hidden,
            onCheckedChange = { onToggleShown() },
            modifier = Modifier.semantics { contentDescription = shownLabel },
        )
    }
    val lines: @Composable (Modifier) -> Unit = { column ->
        Column(modifier = column.alpha(if (hidden) 0.4f else 1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth().clickable { onFocus(null) }.padding(vertical = 4.dp)) {
                RouteBadge(routeId = route.id, overlay = overlay, palette = preferences.routePalette)
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val counts = fleetCounts(schedule, vehicles, vehicleDelays, route.id, null)
                    LineWithCounts(counts, large) { name ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = name) {
                            Text(
                                text = route.longName.ifBlank { stringResource(R.string.routes_both_directions) },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = if (focused && focus.direction == null) FocusBlue else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (isAlerted) {
                                Spacer(Modifier.width(6.dp))
                                Icon(
                                    Icons.Default.Warning,
                                    contentDescription = stringResource(R.string.routes_alert),
                                    tint = AlertOrange,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    }
                    if (counts.total == 0) {
                        Reason(routeReason(schedule, route.id, null, now, timeText))
                    } else {
                        // How it usually does at this hour, not over the whole day.
                        val cell = punctuality.match(route.id, null, now, timeText.zoneId)?.cell
                        if (cell != null) {
                            Reason(stringResource(R.string.routes_usual_ontime, (cell.onTimeShare * 100).roundToInt()))
                        }
                    }
                }
            }
            for (variant in variants) {
                val counts = fleetCounts(schedule, vehicles, vehicleDelays, route.id, variant.direction)
                val color = if (focused && focus.direction == variant.direction) FocusBlue else MaterialTheme.colorScheme.onSurface
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onFocus(variant.direction) }
                        .padding(start = if (large) 12.dp else 46.dp, top = 4.dp, bottom = 4.dp),
                ) {
                    LineWithCounts(counts, large) { title ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = title) {
                            Icon(
                                directionArrow(variant.directionName),
                                contentDescription = null,
                                tint = color,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                directionTitle(variant),
                                style = MaterialTheme.typography.bodySmall,
                                color = color,
                                maxLines = if (large) Int.MAX_VALUE else 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (counts.total == 0) Reason(routeReason(schedule, route.id, variant.direction, now, timeText))
                }
            }
        }
    }

    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        // With large text the star and the switch go under the route instead of taking the width its name needs.
        if (large) {
            Column {
                lines(Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(shownLabel, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    controls()
                }
            }
        } else {
            Row(verticalAlignment = Alignment.Top) {
                lines(Modifier.weight(1f))
                Spacer(Modifier.width(4.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally) { controls() }
            }
        }
    }
}

@Composable
private fun fleetCounts(
    schedule: Schedule?,
    vehicles: List<VehicleSample>,
    vehicleDelays: Map<String, Double>,
    routeId: String,
    direction: Int?,
): FleetCounts = remember(schedule, vehicles, vehicleDelays, routeId, direction) {
    if (schedule == null) {
        FleetCounts()
    } else {
        ServiceStatusBuilder.fleetCounts(schedule, vehicles, vehicleDelays, routeId = routeId, directionId = direction)
    }
}

/** Why there are no buses: nothing is wrong, but it is worth a line. */
@Composable
private fun routeReason(
    schedule: Schedule?,
    routeId: String,
    direction: Int?,
    now: Instant,
    timeText: TimeText,
): String {
    // Looked up once a minute: it reads every trip of the route.
    val outlook = remember(schedule, routeId, direction, now.epochSecond / 60L) {
        schedule?.outlook(routeId = routeId, directionId = direction, at = now)
    }
    return localizedNoBuses(outlook, now, timeText)
}

@Composable
private fun Reason(text: String) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** A name with the number of buses at the right of it, or under it with large text. */
@Composable
private fun LineWithCounts(counts: FleetCounts, large: Boolean, content: @Composable (Modifier) -> Unit) {
    if (large) {
        content(Modifier)
        FleetCountsView(counts)
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            content(Modifier.weight(1f))
            Spacer(Modifier.width(6.dp))
            FleetCountsView(counts)
        }
    }
}

/** How many buses are running, with how many of them are late, on time and early; nothing when there are none. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FleetCountsView(counts: FleetCounts) {
    if (counts.total == 0) return
    val spoken = pluralStringResource(
        R.plurals.routes_fleet_spoken, counts.total, counts.total, counts.late, counts.onTime, counts.early,
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.clearAndSetSemantics { contentDescription = spoken },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Icon(
                Icons.Default.DirectionsBus,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(12.dp),
            )
            Count(counts.total, MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (counts.late > 0) Count(counts.late, StatusColors.veryLate)
        if (counts.onTime > 0) Count(counts.onTime, StatusColors.onTime)
        if (counts.early > 0) Count(counts.early, StatusColors.early)
    }
}

@Composable
private fun Count(value: Int, color: Color) {
    Text(value.toString(), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = color)
}

internal fun directionArrow(directionName: String): ImageVector = when (directionName.lowercase()) {
    "westbound" -> Icons.AutoMirrored.Filled.ArrowBack
    "northbound" -> Icons.Default.ArrowUpward
    "southbound" -> Icons.Default.ArrowDownward
    else -> Icons.AutoMirrored.Filled.ArrowForward
}

/** "Westbound to Airport, Epic Campus" for the direction of a route. */
@Composable
internal fun directionTitle(variant: RouteVariant): String {
    val places = variant.headsigns.map { it.prettyHeadsign() }.joinToString(", ")
    val name = variant.directionName.takeIf { it.isNotBlank() }?.let { localizedDirectionName(it) }
    return when {
        name == null -> places.ifEmpty { stringResource(R.string.direction_fallback, variant.direction) }
        places.isEmpty() -> name
        else -> stringResource(R.string.routes_direction_to, name, places)
    }
}
