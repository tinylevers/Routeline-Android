package dev.kosuke.routeline.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.VerticalAlignBottom
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.East
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.North
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.South
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.West
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.Arrival
import dev.kosuke.routeline.core.BoardingStop
import dev.kosuke.routeline.core.CardinalDirection
import dev.kosuke.routeline.core.Compass
import dev.kosuke.routeline.core.Coordinate
import dev.kosuke.routeline.core.DayType
import dev.kosuke.routeline.core.Geometry
import dev.kosuke.routeline.core.PunctualityTable
import dev.kosuke.routeline.core.Schedule
import dev.kosuke.routeline.core.ScheduledDeparture
import dev.kosuke.routeline.core.ServiceAlert
import dev.kosuke.routeline.core.StopBoard
import dev.kosuke.routeline.core.TripPrediction
import dev.kosuke.routeline.core.VehicleSample
import dev.kosuke.routeline.core.boardingStops
import dev.kosuke.routeline.core.isDropOffOnly
import dev.kosuke.routeline.map.MapOverlay
import dev.kosuke.routeline.map.MapOverlayData
import dev.kosuke.routeline.support.ArrivalStyle
import dev.kosuke.routeline.support.Preferences
import dev.kosuke.routeline.support.RegionUnits
import dev.kosuke.routeline.support.RoutePalette
import dev.kosuke.routeline.support.TimeText
import dev.kosuke.routeline.support.prettyHeadsign
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import kotlin.math.roundToInt

private const val LARGE_TEXT_SCALE = 1.5f
private const val SHOW_DISTANCE_UNDER_METERS = 20_000.0

private val RELIABILITY_COLOR_EARLY = Color(0xFF2563EB)
private val RELIABILITY_COLOR_ON_TIME = Color(0xFF16A34A)
private val RELIABILITY_COLOR_LATE = Color(0xFFEA580C)

/**
 * The board for one stop: what is coming next, live where possible, service alerts, how punctual its routes usually are,
 * and a way into the full timetable.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun StopSheet(
    stop: MapOverlayData.StopInfo,
    showFullTimetable: Boolean,
    showHiddenRoutes: Boolean,
    board: StopBoard.Board,
    alerts: List<ServiceAlert>,
    schedule: Schedule?,
    overlay: MapOverlay?,
    punctuality: PunctualityTable,
    predictions: List<TripPrediction>,
    vehicles: List<VehicleSample>,
    preferences: Preferences,
    userLocation: Coordinate?,
    isFavorite: Boolean,
    hasEarlierWindow: Boolean,
    boardIsExtended: Boolean,
    canShowEarlier: Boolean,
    canShowLater: Boolean,
    now: Instant,
    timeText: TimeText,
    isDark: Boolean,
    onToggleFavorite: () -> Unit,
    onToggleFullTimetable: (Boolean) -> Unit,
    onToggleShowHiddenRoutes: () -> Unit,
    onShowEarlier: () -> Unit,
    onShowLater: () -> Unit,
    onResetBoard: () -> Unit,
    onRefresh: () -> Unit,
    onSelectArrival: (Arrival) -> Unit,
    onSelectTimetableEntry: (ScheduledDeparture, Arrival?) -> Unit,
    onMinimize: () -> Unit,
    onClose: () -> Unit,
    onSelectStop: (String) -> Unit,
    modifier: Modifier = Modifier,
    onDirectionsToStop: (() -> Unit)? = null,
    onOpenPunctuality: ((routeId: String, stopId: String, dayType: DayType, wholeRoute: Boolean) -> Unit)? = null,
) {
    val allRoutesAtStop = overlay?.network?.routesByStop?.get(stop.id).orEmpty()
    val hasHiddenRoutesAtStop = allRoutesAtStop.any { it in preferences.hiddenRoutes }
    val visibleRoutesAtStop = remember(allRoutesAtStop, preferences.hiddenRoutes, showHiddenRoutes) {
        if (showHiddenRoutes) allRoutesAtStop else allRoutesAtStop.filter { it !in preferences.hiddenRoutes }
    }
    val boundText = localizedBound(stop.facing)
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var refreshing by remember(stop.id) { mutableStateOf(false) }

    val minuteBucket = now.epochSecond / 60L
    val reliabilityMatches = remember(stop.id, visibleRoutesAtStop, punctuality, minuteBucket, timeText.zoneId) {
        visibleRoutesAtStop.mapNotNull { routeId ->
            punctuality.match(
                route = routeId,
                stop = stop.id,
                at = now,
                zoneId = timeText.zoneId,
            )?.let { match -> routeId to match }
        }
    }

    fun handleBackToNow() {
        onResetBoard()
        scope.launch {
            listState.animateScrollToItem(0)
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
            val largeText = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
            val title: @Composable (Modifier) -> Unit = { titleModifier ->
                Column(modifier = titleModifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = stop.name,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = if (largeText) 4 else 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() },
                    )
                    StopDetailsLine(stop = stop, boundText = boundText, userLocation = userLocation)
                }
            }
            val buttons: @Composable () -> Unit = {
                if (onDirectionsToStop != null) {
                    IconButton(onClick = onDirectionsToStop) {
                        Icon(
                            imageVector = Icons.Default.Directions,
                            contentDescription = stringResource(R.string.stop_directions_to_here),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                IconButton(onClick = onToggleFavorite) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                        contentDescription = stringResource(
                            if (isFavorite) R.string.favorite_remove else R.string.favorite_add,
                        ),
                        tint = if (isFavorite) Color(0xFFF59E0B) else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onMinimize) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = stringResource(R.string.action_minimize),
                    )
                }
                IconButton(onClick = onClose) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.action_close),
                    )
                }
            }
            // With large text the buttons go on a row of their own, so that the name has the whole width.
            if (largeText) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { buttons() }
                title(Modifier.fillMaxWidth())
            } else {
                Row(verticalAlignment = Alignment.Top) {
                    title(Modifier.weight(1f))
                    buttons()
                }
            }
            if (visibleRoutesAtStop.isNotEmpty()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp),
                ) {
                    for (routeId in visibleRoutesAtStop) {
                        RouteBadge(routeId = routeId, overlay = overlay, palette = preferences.routePalette, compact = true)
                    }
                }
            }
        }

        HorizontalDivider()

        if (showFullTimetable && schedule != null) {
            TimetableView(
                stopId = stop.id,
                schedule = schedule,
                overlay = overlay,
                predictions = predictions,
                vehicles = vehicles,
                now = now,
                timeText = timeText,
                palette = preferences.routePalette,
                hiddenRoutes = if (showHiddenRoutes) emptySet() else preferences.hiddenRoutes,
                showDelays = preferences.showDelayDetails && preferences.showScheduledTimes,
                onBackToLive = { onToggleFullTimetable(false) },
                onSelectEntry = onSelectTimetableEntry,
                modifier = Modifier.fillMaxSize(),
            )
            return@Column
        }

        // Where nobody can get on, the board gives way to the stops nearby to board at.
        val dropOffOnly = remember(stop.id, schedule) { schedule?.isDropOffOnly(stop.id) == true }
        val boardingStops = remember(stop.id, schedule) {
            if (dropOffOnly) schedule?.boardingStops(near = stop.id).orEmpty() else emptyList()
        }
        val arrivals = board.arrivals
        // A stop served in more than one direction (a terminus, a loop) says which way each bus goes.
        val directions = arrivals.associate { it.tripId to schedule?.trips?.get(it.tripId)?.directionName.orEmpty() }
        val mixed = directions.values.filter { it.isNotEmpty() }.distinct().size > 1
        val firstNotGone = arrivals.indexOfFirst { !it.hasGone(now) }
        val firstComing = arrivals.indexOfFirst { !it.hasGone(now) && !it.isUnconfirmed(now) }
        val anyGone = arrivals.any { it.hasGone(now) }

        // Pulling the board down brings it back to the departures around now, with fresh data.
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                scope.launch {
                    refreshing = true
                    handleBackToNow()
                    onRefresh()
                    delay(1_000)
                    refreshing = false
                }
            },
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(bottom = 28.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(alerts, key = { "alert-${it.id}" }) { alert ->
                    AlertRow(alert = alert)
                    HorizontalDivider()
                }

                if (dropOffOnly) {
                    item(key = "drop-off-only") {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        ) {
                            Icon(
                                Icons.Default.VerticalAlignBottom,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = stringResource(R.string.stop_drop_off_only),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                    items(boardingStops, key = { "boarding-${it.stop.id}" }) { candidate ->
                        BoardingStopRow(candidate, overlay, preferences, onSelectStop)
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    }
                }

                if (!dropOffOnly) item(key = "earlier-controls") {
                    BoardControls(
                        label = stringResource(
                            if (hasEarlierWindow) R.string.stop_even_earlier else R.string.stop_earlier_departures,
                        ),
                        icon = Icons.Default.KeyboardArrowUp,
                        enabled = canShowEarlier,
                        onClick = onShowEarlier,
                        onBackToNow = if (boardIsExtended) ::handleBackToNow else null,
                    )
                }

                if (arrivals.isEmpty() && !dropOffOnly) {
                    item(key = "empty-departures") {
                        Text(
                            text = stringResource(
                                if (schedule == null) R.string.stop_loading_timetable else R.string.stop_no_departures,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 20.dp),
                        )
                    }
                }

                itemsIndexed(arrivals, key = { _, arrival -> arrival.id }) { index, arrival ->
                    // Where "now" is, when earlier departures are shown above it.
                    if (index == firstNotGone && anyGone) NowMarker(timeText.clock(now))
                    if (index == firstComing && board.isLater) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        ) {
                            Icon(
                                Icons.Default.Bedtime,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = stringResource(R.string.stop_service_resumes),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    ArrivalRow(
                        arrival = arrival,
                        direction = if (mixed) directions[arrival.tripId]?.takeIf { it.isNotEmpty() } else null,
                        overlay = overlay,
                        punctuality = punctuality,
                        preferences = preferences,
                        now = now,
                        timeText = timeText,
                        onClick = { onSelectArrival(arrival) },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                }

                if (!dropOffOnly) item(key = "later-controls") {
                    BoardControls(
                        label = stringResource(R.string.stop_later_departures),
                        icon = Icons.Default.KeyboardArrowDown,
                        enabled = canShowLater,
                        onClick = onShowLater,
                        onBackToNow = if (boardIsExtended) ::handleBackToNow else null,
                    )
                }

                // How early, on time and late each route has been here at this time of day.
                if (reliabilityMatches.isNotEmpty()) {
                    item(key = "reliability-header") {
                        HorizontalDivider(modifier = Modifier.padding(top = 4.dp))
                        Text(
                            text = stringResource(R.string.stop_usually_at_stop),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                                .semantics { heading() },
                        )
                    }

                    items(reliabilityMatches, key = { (routeId, _) -> "rel-$routeId" }) { (routeId, match) ->
                        StopReliabilityRow(
                            routeId = routeId,
                            match = match,
                            recordedDays = punctuality.days,
                            overlay = overlay,
                            palette = preferences.routePalette,
                            timeText = timeText,
                            onClick = if (onOpenPunctuality != null) {
                                {
                                    onOpenPunctuality(
                                        routeId,
                                        stop.id,
                                        match.dayType,
                                        match.scope == PunctualityTable.Scope.ROUTE,
                                    )
                                }
                            } else {
                                null
                            },
                        )
                    }

                    item(key = "reliability-footer") {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.stop_reliability_footer),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (punctuality.days in 1..6) {
                                Text(
                                    text = pluralStringResource(
                                        R.plurals.stop_reliability_rough_days,
                                        punctuality.days,
                                        punctuality.days,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = RELIABILITY_COLOR_LATE,
                                )
                            }
                        }
                    }
                } else if (punctuality.days > 0 && visibleRoutesAtStop.isNotEmpty()) {
                    item(key = "reliability-empty") {
                        HorizontalDivider(modifier = Modifier.padding(top = 4.dp))
                        Text(
                            text = stringResource(R.string.stop_reliability_not_enough_history),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        )
                    }
                }

                if (hasHiddenRoutesAtStop) {
                    item(key = "hidden-routes-toggle") {
                        HorizontalDivider(modifier = Modifier.padding(top = 4.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .toggleable(value = showHiddenRoutes, role = Role.Switch) { onToggleShowHiddenRoutes() }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.stop_show_hidden_routes),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                            )
                            Switch(checked = showHiddenRoutes, onCheckedChange = null)
                        }
                    }
                }

                if (schedule != null && !dropOffOnly) {
                    item(key = "full-timetable-row") {
                        HorizontalDivider(modifier = Modifier.padding(top = 4.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onToggleFullTimetable(true) }
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                                .semantics(mergeDescendants = true) {},
                        ) {
                            Icon(
                                imageVector = Icons.Default.CalendarMonth,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = stringResource(R.string.stop_full_timetable),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Which way the stop faces, its number and how far it is, on one line or wrapped in a narrow panel. */
@Composable
private fun StopDetailsLine(stop: MapOverlayData.StopInfo, boundText: String?, userLocation: Coordinate?) {
    val meters = userLocation?.let { Geometry.distance(it, Coordinate(stop.latitude, stop.longitude)) }
    val distance = meters?.takeIf { it < SHOW_DISTANCE_UNDER_METERS }?.let { TimeText.distance(it, RegionUnits.imperial) }
    val details = listOfNotNull(
        stop.code.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.stop_code_format, it) },
        distance,
    ).joinToString(" \u00B7 ")

    // One line with a dot between the two when it fits; otherwise a line each, with no dot left hanging.
    Layout(
        modifier = Modifier.semantics(mergeDescendants = true) {},
        content = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (boundText != null) {
                    Icon(
                        imageVector = compassArrow(stop.facing),
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(3.dp))
                    Text(boundText, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                }
            }
            Text(
                text = "\u00B7",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = details,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val (side, dot, rest) = measurables.map { it.measure(loose) }
        val gap = 6.dp.roundToPx()
        val both = side.width > 0 && details.isNotEmpty()
        val oneLine = both && side.width + dot.width + rest.width + 2 * gap <= constraints.maxWidth
        val width = if (oneLine) side.width + dot.width + rest.width + 2 * gap else maxOf(side.width, rest.width)
        // On one line the three sit on a common baseline: Japanese and Latin letters are not the same height.
        val line = listOf(side, dot, rest)
        val baselines = line.map { it[FirstBaseline].takeIf { b -> b != AlignmentLine.Unspecified } ?: it.height }
        val baseline = baselines.max()
        val height = if (oneLine) {
            line.indices.maxOf { baseline - baselines[it] + line[it].height }
        } else {
            side.height + rest.height
        }
        layout(width.coerceIn(constraints.minWidth, constraints.maxWidth), height) {
            if (oneLine) {
                side.placeRelative(0, baseline - baselines[0])
                dot.placeRelative(side.width + gap, baseline - baselines[1])
                rest.placeRelative(side.width + dot.width + 2 * gap, baseline - baselines[2])
            } else {
                side.placeRelative(0, 0)
                rest.placeRelative(0, side.height)
            }
        }
    }
}

internal fun compassArrow(degrees: Int?): ImageVector = when (Compass.direction(degrees)) {
    CardinalDirection.NORTH -> Icons.Default.North
    CardinalDirection.EAST -> Icons.Default.East
    CardinalDirection.SOUTH -> Icons.Default.South
    CardinalDirection.WEST -> Icons.Default.West
    null -> Icons.Default.Place
}

/** A stop nearby where one of this stop's routes picks riders up. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BoardingStopRow(
    candidate: BoardingStop,
    overlay: MapOverlay?,
    preferences: Preferences,
    onSelectStop: (String) -> Unit,
) {
    val details = listOfNotNull(
        localizedBound(candidate.stop.facing),
        TimeText.distance(candidate.meters, RegionUnits.imperial),
    )
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onSelectStop(candidate.stop.id) }
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .semantics(mergeDescendants = true) {},
    ) {
        Text(text = candidate.stop.name, style = MaterialTheme.typography.bodyLarge)
        Text(
            text = details.joinToString(" \u00B7 "),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (routeId in candidate.routeIds) {
                RouteBadge(routeId = routeId, overlay = overlay, palette = preferences.routePalette, compact = true)
            }
        }
    }
}

/** The button that reaches further back or forward, and the way back once the board has been extended. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BoardControls(
    label: String,
    icon: ImageVector,
    enabled: Boolean,
    onClick: () -> Unit,
    onBackToNow: (() -> Unit)?,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        TextButton(onClick = onClick, enabled = enabled) {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text(label)
        }
        if (onBackToNow != null) {
            TextButton(onClick = onBackToNow) {
                Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(stringResource(R.string.stop_back_to_now))
            }
        }
    }
}

/** A line across the board at the current time. */
@Composable
private fun NowMarker(clock: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        HorizontalDivider(color = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), modifier = Modifier.weight(1f))
        Text(
            text = stringResource(R.string.stop_now_divider, clock),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), modifier = Modifier.weight(1f))
    }
}

/**
 * One departure: the route, where it goes, whether it is live, and its times. With the largest text the times go under the
 * destination, so that nothing is squeezed.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ArrivalRow(
    arrival: Arrival,
    direction: String?,
    overlay: MapOverlay?,
    punctuality: PunctualityTable,
    preferences: Preferences,
    now: Instant,
    timeText: TimeText,
    onClick: () -> Unit,
) {
    val gone = arrival.hasGone(now)
    val large = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE

    val destination: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = arrival.headsign.prettyHeadsign(),
                    style = MaterialTheme.typography.bodyLarge,
                    textDecoration = if (arrival.cancelled || arrival.skipped) TextDecoration.LineThrough else null,
                    modifier = Modifier.alignByBaseline(),
                )
                if (direction != null) {
                    Text(
                        text = localizedDirectionName(direction),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.alignByBaseline(),
                    )
                }
            }
            LiveStatus(
                arrival = arrival,
                showDelay = preferences.showDelayDetails,
                unconfirmed = arrival.isUnconfirmed(now),
                departed = gone,
            )
        }
    }
    val badge: @Composable () -> Unit = {
        RouteBadge(routeId = arrival.routeId, overlay = overlay, palette = preferences.routePalette)
    }
    val row = Modifier
        .fillMaxWidth()
        .clickable(onClick = onClick)
        .alpha(if (gone) 0.6f else 1f)
        .padding(horizontal = 16.dp, vertical = 10.dp)
        .semantics(mergeDescendants = true) {}

    if (large) {
        Column(modifier = row, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                badge()
                destination(Modifier.weight(1f))
            }
            Box(contentAlignment = Alignment.CenterEnd, modifier = Modifier.fillMaxWidth()) {
                ArrivalTimes(arrival, punctuality, preferences, now, timeText)
            }
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = row) {
            badge()
            Spacer(Modifier.width(12.dp))
            destination(Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            ArrivalTimes(arrival, punctuality, preferences, now, timeText)
        }
    }
}

/**
 * The right side of a row: the time of a bus that has gone, of a trip no bus has been seen on, the timetable's time with
 * the live one under it, or the live time with its range.
 */
@Composable
private fun ArrivalTimes(
    arrival: Arrival,
    punctuality: PunctualityTable,
    preferences: Preferences,
    now: Instant,
    timeText: TimeText,
) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val small = MaterialTheme.typography.labelMedium
    val large = MaterialTheme.typography.titleLarge
    val isLive = arrival.status == Arrival.Status.LIVE
    val minutes = arrival.minutes(now)
    val countdown = preferences.arrivalStyle == ArrivalStyle.COUNTDOWN && minutes < 60

    // Where the bus has turned up in 9 of 10 past cases for a prediction this far ahead.
    val window = if (isLive) {
        punctuality.window((arrival.expected.epochSecond - now.epochSecond).toDouble())
    } else {
        null
    }
    val range = window?.let {
        val earliest = maxOf(now, arrival.expected.plusSeconds(it.earliest.toLong()))
        val latest = arrival.expected.plusSeconds(it.latest.toLong())
        if (countdown) {
            localizedMinuteRange(earliest, latest, now)
        } else {
            timeText.clockRange(earliest, latest).takeIf { timeText.clock(earliest) != timeText.clock(latest) }
        }
    }

    Column(horizontalAlignment = Alignment.End) {
        when {
            arrival.cancelled || arrival.skipped -> Text(
                text = timeText.clock(arrival.scheduled),
                style = large,
                color = quiet,
                textDecoration = TextDecoration.LineThrough,
            )
            arrival.hasGone(now) -> Text(timeText.clock(arrival.expected), style = large, color = quiet)
            arrival.isUnconfirmed(now) -> {
                Text(timeText.clock(arrival.scheduled), style = large)
                val late = ((now.epochSecond - arrival.scheduled.epochSecond) / 60L).toInt()
                Text(
                    text = if (late < 1) {
                        stringResource(R.string.arrival_due_now)
                    } else {
                        stringResource(R.string.arrival_due_min_ago, late)
                    },
                    style = small,
                    fontWeight = FontWeight.SemiBold,
                    color = StatusColors.late,
                )
            }
            preferences.showDelayDetails && preferences.showScheduledTimes -> {
                // The timetable's time leads: a live time never replaces it.
                Text(timeText.clock(arrival.scheduled), style = large)
                if (isLive) {
                    Text(
                        text = if (countdown) localizedArrival(arrival, now, timeText) else timeText.clock(arrival.expected),
                        style = small,
                        fontWeight = FontWeight.SemiBold,
                        color = StatusColors.delay(arrival.delay) ?: StatusColors.onTime,
                    )
                } else if (countdown) {
                    Text(localizedArrival(arrival, now, timeText), style = small, color = quiet)
                }
                if (range != null) Text(range, style = MaterialTheme.typography.labelSmall, color = quiet)
            }
            else -> {
                Text(
                    text = localizedArrival(arrival, now, timeText),
                    style = large,
                    fontWeight = if (isLive) FontWeight.SemiBold else FontWeight.Normal,
                )
                val below = range ?: if (countdown) timeText.clock(arrival.expected) else null
                if (below != null) Text(below, style = small, color = quiet)
            }
        }
    }
}

/**
 * Full-width stop punctuality card matching iOS `ReliabilityRow`: route badge + proportional
 * early/on-time/late bar, color-coded percentages, scope/sample summary, and tap-to-open detail.
 */
@Composable
private fun StopReliabilityRow(
    routeId: String,
    match: PunctualityTable.Match,
    recordedDays: Int,
    overlay: MapOverlay?,
    palette: RoutePalette,
    timeText: TimeText,
    onClick: (() -> Unit)?,
) {
    val cell = match.cell
    val earlyPct = (cell.earlyShare * 100.0).roundToInt()
    val onTimePct = (cell.onTimeShare * 100.0).roundToInt()
    val latePct = (cell.lateShare * 100.0).roundToInt()

    val dayLabel = when (match.dayType) {
        DayType.WEEKDAY -> stringResource(R.string.punctuality_weekdays)
        DayType.WEEKEND -> stringResource(R.string.punctuality_weekends)
    }
    val hourText = formatHourLabel(match.hour, timeText)
    val aroundText = stringResource(R.string.stop_reliability_around, hourText)
    val scopeText = when (match.scope) {
        PunctualityTable.Scope.STOP -> stringResource(R.string.punctuality_this_stop)
        PunctualityTable.Scope.ROUTE -> stringResource(R.string.punctuality_whole_route)
    }
    val arrivalsText = pluralStringResource(R.plurals.punctuality_arrivals_count, cell.n, cell.n)
    val daysText = pluralStringResource(R.plurals.stop_reliability_days_recorded, recordedDays, recordedDays)
    val summaryLine = "$dayLabel $aroundText \u00B7 $scopeText \u00B7 $arrivalsText \u00B7 $daysText"

    Surface(
        shape = RoundedCornerShape(12.dp),
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .semantics(mergeDescendants = true) {},
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    RouteBadge(
                        routeId = routeId,
                        overlay = overlay,
                        palette = palette,
                    )
                    ReliabilityBar(
                        earlyShare = cell.earlyShare.toFloat(),
                        onTimeShare = cell.onTimeShare.toFloat(),
                        lateShare = cell.lateShare.toFloat(),
                        modifier = Modifier.weight(1f),
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.stop_reliability_early_pct, earlyPct),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = RELIABILITY_COLOR_EARLY,
                    )
                    Text(
                        text = stringResource(R.string.stop_reliability_ontime_pct, onTimePct),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = RELIABILITY_COLOR_ON_TIME,
                    )
                    Text(
                        text = stringResource(R.string.stop_reliability_late_pct, latePct),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = RELIABILITY_COLOR_LATE,
                    )
                }

                Text(
                    text = summaryLine,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (onClick != null) {
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun ReliabilityBar(
    earlyShare: Float,
    onTimeShare: Float,
    lateShare: Float,
    modifier: Modifier = Modifier,
) {
    val total = (earlyShare + onTimeShare + lateShare).coerceAtLeast(0.01f)
    Row(
        modifier = modifier
            .height(10.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        if (earlyShare > 0.005f) {
            Box(
                modifier = Modifier
                    .weight((earlyShare / total).coerceAtLeast(0.02f))
                    .fillMaxHeight()
                    .background(RELIABILITY_COLOR_EARLY),
            )
        }
        if (onTimeShare > 0.005f) {
            Box(
                modifier = Modifier
                    .weight((onTimeShare / total).coerceAtLeast(0.02f))
                    .fillMaxHeight()
                    .background(RELIABILITY_COLOR_ON_TIME),
            )
        }
        if (lateShare > 0.005f) {
            Box(
                modifier = Modifier
                    .weight((lateShare / total).coerceAtLeast(0.02f))
                    .fillMaxHeight()
                    .background(RELIABILITY_COLOR_LATE),
            )
        }
    }
}
