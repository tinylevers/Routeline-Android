package dev.kosuke.routeline.ui

import android.content.Intent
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.Arrival
import dev.kosuke.routeline.core.DayType
import dev.kosuke.routeline.core.PunctualityTable
import dev.kosuke.routeline.core.Schedule
import dev.kosuke.routeline.core.ScheduledDeparture
import dev.kosuke.routeline.core.ServiceAlert
import dev.kosuke.routeline.core.TripPrediction
import dev.kosuke.routeline.core.VehicleSample
import dev.kosuke.routeline.map.BusMetadata
import dev.kosuke.routeline.map.MapOverlay
import dev.kosuke.routeline.map.MapOverlayData
import dev.kosuke.routeline.support.ArrivalStyle
import dev.kosuke.routeline.support.Preferences
import dev.kosuke.routeline.support.RoutePalette
import dev.kosuke.routeline.support.TimeText
import dev.kosuke.routeline.support.formatDestinationHeadsign
import kotlinx.coroutines.launch
import java.time.Instant
import kotlin.math.abs
import kotlin.math.roundToInt

private val RELIABILITY_COLOR_EARLY = Color(0xFF2563EB)
private val RELIABILITY_COLOR_ON_TIME = Color(0xFF16A34A)
private val RELIABILITY_COLOR_LATE = Color(0xFFEA580C)

/**
 * Stop detail sheet showing live vs scheduled departures, delay badges, calibrated 90%
 * prediction windows, symmetric earlier/later board controls, service alerts, per-route
 * historical punctuality ("Usually at this stop"), and full 7-day timetable.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StopSheet(
    stop: MapOverlayData.StopInfo,
    showFullTimetable: Boolean,
    showHiddenRoutes: Boolean,
    arrivals: List<Arrival>,
    alerts: List<ServiceAlert>,
    schedule: Schedule?,
    overlay: MapOverlay?,
    punctuality: PunctualityTable,
    predictions: List<TripPrediction>,
    vehicles: List<VehicleSample>,
    preferences: Preferences,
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
    onFocusRoute: (String) -> Unit,
    onSelectArrival: (Arrival) -> Unit,
    onSelectTimetableEntry: (ScheduledDeparture, Arrival?) -> Unit,
    onMinimize: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onDirectionsToStop: (() -> Unit)? = null,
    onOpenPunctuality: ((routeId: String, stopId: String, dayType: DayType, wholeRoute: Boolean) -> Unit)? = null,
) {
    val allRoutesAtStop = overlay?.network?.routesByStop?.get(stop.id).orEmpty()
    val hasHiddenRoutesAtStop = allRoutesAtStop.any { it in preferences.hiddenRoutes }
    val visibleRoutesAtStop = remember(allRoutesAtStop, preferences.hiddenRoutes, showHiddenRoutes) {
        if (showHiddenRoutes || preferences.hiddenRoutes.isEmpty()) {
            allRoutesAtStop
        } else {
            val filtered = allRoutesAtStop.filter { it !in preferences.hiddenRoutes }
            filtered.ifEmpty { allRoutesAtStop }
        }
    }
    val boundText = localizedBound(stop.facing)
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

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
        // Sheet Header
        Row(
            verticalAlignment = Alignment.Top,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stop.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 2.dp),
                ) {
                    if (boundText != null) {
                        Text(
                            text = boundText,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    if (stop.code.isNotEmpty()) {
                        Text(
                            text = if (boundText != null) {
                                "\u00B7 ${stringResource(R.string.stop_code_format, stop.code)}"
                            } else {
                                stringResource(R.string.stop_code_format, stop.code)
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (visibleRoutesAtStop.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(top = 6.dp),
                    ) {
                        for (routeId in visibleRoutesAtStop) {
                            RouteBadge(
                                routeId = routeId,
                                overlay = overlay,
                                palette = preferences.routePalette,
                                isDark = isDark,
                                modifier = Modifier.clickable { onFocusRoute(routeId) },
                            )
                        }
                    }
                }
            }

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
                    contentDescription = stringResource(R.string.stop_favorite_toggle),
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

        HorizontalDivider()

        if (showFullTimetable && schedule != null) {
            TimetableView(
                stopId = stop.id,
                routesAtStop = allRoutesAtStop,
                schedule = schedule,
                overlay = overlay,
                predictions = predictions,
                vehicles = vehicles,
                now = now,
                timeText = timeText,
                palette = preferences.routePalette,
                isDark = isDark,
                onBackToLive = { onToggleFullTimetable(false) },
                onSelectEntry = onSelectTimetableEntry,
                modifier = Modifier.fillMaxSize(),
            )
            return@Column
        }

        val (goneArrivals, upcomingArrivals) = arrivals.partition { it.hasGone(now) }

        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(bottom = 28.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            // Active Service Alerts (tap to expand)
            if (alerts.isNotEmpty()) {
                items(alerts, key = { "alert-${it.id}" }) { alert ->
                    StopAlertBanner(alert = alert)
                }
            }

            // Earlier departures & Back to now bar (consistent TextButton style)
            item(key = "earlier-controls") {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    TextButton(
                        onClick = onShowEarlier,
                        enabled = canShowEarlier,
                    ) {
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowUp,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(
                                if (hasEarlierWindow) {
                                    R.string.stop_even_earlier
                                } else {
                                    R.string.stop_earlier_departures
                                },
                            ),
                        )
                    }
                    if (boardIsExtended) {
                        BackToNowButton(onClick = ::handleBackToNow)
                    }
                }
            }

            // Gone departures (when earlier window active)
            if (goneArrivals.isNotEmpty()) {
                items(goneArrivals, key = { "gone-${it.id}" }) { arrival ->
                    ArrivalRow(
                        arrival = arrival,
                        overlay = overlay,
                        punctuality = punctuality,
                        preferences = preferences,
                        now = now,
                        timeText = timeText,
                        isDark = isDark,
                        isGone = true,
                        onClick = { onSelectArrival(arrival) },
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                    )
                }

                // "Now" divider
                item(key = "now-divider") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                    ) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "${stringResource(R.string.stop_now_divider)} \u00B7 ${timeText.clock(now)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 8.dp),
                        )
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // Upcoming departures
            if (upcomingArrivals.isEmpty() && goneArrivals.isEmpty()) {
                item(key = "empty-departures") {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 28.dp, horizontal = 16.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.stop_no_departures),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                items(upcomingArrivals, key = { it.id }) { arrival ->
                    ArrivalRow(
                        arrival = arrival,
                        overlay = overlay,
                        punctuality = punctuality,
                        preferences = preferences,
                        now = now,
                        timeText = timeText,
                        isDark = isDark,
                        isGone = false,
                        onClick = { onSelectArrival(arrival) },
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                    )
                }
            }

            // Later departures & Back to now bar (matching TextButton style with Earlier)
            item(key = "later-controls") {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                ) {
                    TextButton(
                        onClick = onShowLater,
                        enabled = canShowLater,
                    ) {
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(text = stringResource(R.string.stop_later_departures))
                    }
                    if (boardIsExtended) {
                        BackToNowButton(onClick = ::handleBackToNow)
                    }
                }
            }

            // Per-route stop punctuality section ("Usually at this stop")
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
                        isDark = isDark,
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
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.stop_reliability_footer),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (punctuality.days in 1..6) {
                            Text(
                                text = pluralStringResource(R.plurals.stop_reliability_rough_days, punctuality.days, punctuality.days),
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

            // Show hidden routes toggle (when any route serving this stop is hidden)
            if (hasHiddenRoutesAtStop) {
                item(key = "hidden-routes-toggle") {
                    HorizontalDivider(modifier = Modifier.padding(top = 4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onToggleShowHiddenRoutes)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.stop_show_hidden_routes),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Switch(
                            checked = showHiddenRoutes,
                            onCheckedChange = { onToggleShowHiddenRoutes() },
                        )
                    }
                }
            }

            // Full 7-day timetable row
            if (schedule != null) {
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

@Composable
private fun BackToNowButton(onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Icon(
            imageVector = Icons.Default.Schedule,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(text = stringResource(R.string.stop_back_to_now))
    }
}

@Composable
private fun StopAlertBanner(alert: ServiceAlert) {
    var expanded by remember(alert.id) { mutableStateOf(false) }
    val context = LocalContext.current
    val hasDetail = alert.detail.isNotBlank()
    val safeUrl = alert.url?.trim()?.takeIf {
        it.startsWith("https://") || it.startsWith("http://")
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f))
            .then(if (hasDetail) Modifier.clickable { expanded = !expanded } else Modifier)
            .padding(10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(
                imageVector = Icons.Default.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = alert.header.ifBlank { stringResource(R.string.service_alert_fallback) },
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
            )
            if (hasDetail) {
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        if (expanded && hasDetail) {
            Text(
                text = alert.detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.padding(top = 6.dp),
            )
            if (safeUrl != null) {
                TextButton(
                    onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, safeUrl.toUri()))
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(text = stringResource(R.string.info_open_link))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ArrivalRow(
    arrival: Arrival,
    overlay: MapOverlay?,
    punctuality: PunctualityTable,
    preferences: Preferences,
    now: Instant,
    timeText: TimeText,
    isDark: Boolean,
    isGone: Boolean,
    onClick: () -> Unit,
) {
    val isLive = arrival.status == Arrival.Status.LIVE && !arrival.cancelled
    val isUnconfirmed = arrival.isUnconfirmed(now)
    val patternNum = BusMetadata.pattern(arrival.headsign)
    val displayHeadsign = arrival.headsign.formatDestinationHeadsign(patternNum != null)
    val minutesUntil = arrival.minutes(now)

    // Calibrated 90% prediction window for live departures
    val liveRangeText: String? = if (isLive && preferences.showDelayDetails && !isGone) {
        val leadSeconds = (arrival.expected.epochSecond - now.epochSecond).toDouble()
        val predWin = if (leadSeconds > 60.0) punctuality.window(leadSeconds) else null
        if (predWin != null) {
            val earliest = arrival.expected.plusSeconds(predWin.earliest.toLong())
            val latest = arrival.expected.plusSeconds(predWin.latest.toLong())
            if (preferences.arrivalStyle == ArrivalStyle.COUNTDOWN && minutesUntil < 60) {
                localizedMinuteRange(earliest, latest, now)
            } else {
                timeText.clockRange(earliest, latest)
            }
        } else {
            null
        }
    } else {
        null
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .alpha(if (isGone) 0.55f else 1.0f)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .semantics(mergeDescendants = true) {},
    ) {
        RouteBadge(
            routeId = arrival.routeId,
            overlay = overlay,
            palette = preferences.routePalette,
            isDark = isDark,
            patternSuffix = patternNum,
        )

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = displayHeadsign,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                textDecoration = if (arrival.cancelled) TextDecoration.LineThrough else null,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                when {
                    arrival.cancelled -> {
                        Text(
                            text = stringResource(R.string.arrival_cancelled),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    isLive -> {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(RELIABILITY_COLOR_ON_TIME),
                        )
                        val delaySec = arrival.delay ?: 0
                        val delayText = if (preferences.showDelayDetails) {
                            localizedDelay(arrival.delay) ?: stringResource(R.string.arrival_live)
                        } else {
                            stringResource(R.string.arrival_live)
                        }
                        val delayColor = if (preferences.showDelayDetails) {
                            when {
                                delaySec > 300 -> Color(0xFFDC2626)
                                delaySec < -120 -> RELIABILITY_COLOR_EARLY
                                else -> RELIABILITY_COLOR_ON_TIME
                            }
                        } else {
                            RELIABILITY_COLOR_ON_TIME
                        }
                        Text(
                            text = delayText,
                            style = MaterialTheme.typography.labelSmall,
                            color = delayColor,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (preferences.showDelayDetails && (preferences.showScheduledTimes || abs(delaySec) >= 60)) {
                            Text(
                                text = "\u00B7 ${stringResource(R.string.arrival_sched_short, timeText.clock(arrival.scheduled))}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    isUnconfirmed -> {
                        val minsAgo = abs(minutesUntil).coerceAtLeast(1)
                        Text(
                            text = stringResource(R.string.arrival_unconfirmed, minsAgo),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFD97706),
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    else -> {
                        Text(
                            text = "${stringResource(R.string.arrival_scheduled)} \u00B7 ${timeText.clock(arrival.scheduled)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.width(8.dp))

        // Right-aligned primary time / countdown + 90% prediction window or clock sub-line
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = if (isGone) timeText.clock(arrival.expected) else localizedArrival(arrival, now, timeText),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (isLive && !isGone) FontWeight.Bold else FontWeight.Normal,
                color = when {
                    arrival.cancelled -> MaterialTheme.colorScheme.error
                    isGone -> MaterialTheme.colorScheme.onSurfaceVariant
                    isLive -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurface
                },
            )
            if (!isGone && !arrival.cancelled) {
                val subLine = when {
                    liveRangeText != null -> liveRangeText
                    isLive && preferences.arrivalStyle == ArrivalStyle.COUNTDOWN && minutesUntil < 60 ->
                        timeText.clock(arrival.expected)
                    else -> null
                }
                if (subLine != null) {
                    Text(
                        text = subLine,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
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
    isDark: Boolean,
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
                        isDark = isDark,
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
