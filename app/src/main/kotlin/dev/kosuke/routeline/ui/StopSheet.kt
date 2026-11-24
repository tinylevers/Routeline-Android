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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.Arrival
import dev.kosuke.routeline.core.PunctualityTable
import dev.kosuke.routeline.core.Schedule
import dev.kosuke.routeline.core.ScheduledDeparture
import dev.kosuke.routeline.core.ServiceAlert
import dev.kosuke.routeline.core.TripPrediction
import dev.kosuke.routeline.core.VehicleSample
import dev.kosuke.routeline.map.BusMetadata
import dev.kosuke.routeline.map.MapOverlay
import dev.kosuke.routeline.map.MapOverlayData
import dev.kosuke.routeline.support.CompassUi
import dev.kosuke.routeline.support.Preferences
import dev.kosuke.routeline.support.RoutePalette
import dev.kosuke.routeline.support.TimeText
import dev.kosuke.routeline.support.formatDestinationHeadsign
import dev.kosuke.routeline.support.prettyHeadsign
import java.time.Instant
import kotlin.math.abs

/**
 * Stop detail sheet showing live vs scheduled departures, delay badges, 90% punctuality
 * uncertainty windows, earlier/later board controls, service alerts, and full 7-day timetable.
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
    onOpenPunctuality: ((routeId: String, stopId: String) -> Unit)? = null,
) {
    val routesAtStop = overlay?.network?.routesByStop?.get(stop.id).orEmpty()
    val hasHiddenRoutesAtStop = routesAtStop.any { it in preferences.hiddenRoutes }
    val boundText = CompassUi.bound(stop.facing)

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
                    if (stop.code.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.stop_code_format, stop.code),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (boundText != null) {
                        Text(
                            text = "\u00B7 $boundText",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (routesAtStop.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(top = 6.dp),
                    ) {
                        for (routeId in routesAtStop) {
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
            if (schedule != null) {
                IconButton(onClick = { onToggleFullTimetable(!showFullTimetable) }) {
                    Icon(
                        imageVector = Icons.Default.CalendarMonth,
                        contentDescription = stringResource(R.string.stop_full_timetable),
                        tint = if (showFullTimetable) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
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
                routesAtStop = routesAtStop,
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
            contentPadding = PaddingValues(bottom = 24.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            // Active Service Alerts
            if (alerts.isNotEmpty()) {
                items(alerts, key = { "alert-${it.id}" }) { alert ->
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f))
                            .padding(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(18.dp),
                        )
                        Column {
                            Text(
                                text = alert.header.ifBlank { "Service Alert" },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                            if (alert.detail.isNotBlank()) {
                                Text(
                                    text = alert.detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            // Earlier departures & Back to now bar
            item(key = "earlier-controls") {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    TextButton(onClick = onShowEarlier) {
                        Text(text = stringResource(R.string.stop_earlier_departures))
                    }
                    if (hasEarlierWindow) {
                        TextButton(onClick = onResetBoard) {
                            Text(text = stringResource(R.string.stop_back_to_now))
                        }
                    }
                }
            }

            // Gone departures (when earlier window active)
            if (goneArrivals.isNotEmpty()) {
                items(goneArrivals, key = { "gone-${it.id}" }) { arrival ->
                    ArrivalRow(
                        arrival = arrival,
                        stopId = stop.id,
                        overlay = overlay,
                        punctuality = punctuality,
                        preferences = preferences,
                        now = now,
                        timeText = timeText,
                        isDark = isDark,
                        isGone = true,
                        onOpenPunctuality = onOpenPunctuality,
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
                            text = stringResource(R.string.stop_now_divider),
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
                            .padding(vertical = 32.dp),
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
                        stopId = stop.id,
                        overlay = overlay,
                        punctuality = punctuality,
                        preferences = preferences,
                        now = now,
                        timeText = timeText,
                        isDark = isDark,
                        isGone = false,
                        onOpenPunctuality = onOpenPunctuality,
                        onClick = { onSelectArrival(arrival) },
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                    )
                }
            }

            // Footer: Later departures + Show hidden routes
            item(key = "footer-controls") {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    OutlinedButton(onClick = onShowLater) {
                        Text(text = stringResource(R.string.stop_later_departures))
                    }
                    if (hasHiddenRoutesAtStop) {
                        TextButton(onClick = onToggleShowHiddenRoutes) {
                            Text(
                                text = stringResource(
                                    if (showHiddenRoutes) {
                                        R.string.stop_hide_hidden_routes
                                    } else {
                                        R.string.stop_show_hidden_routes
                                    },
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArrivalRow(
    arrival: Arrival,
    stopId: String,
    overlay: MapOverlay?,
    punctuality: PunctualityTable,
    preferences: Preferences,
    now: Instant,
    timeText: TimeText,
    isDark: Boolean,
    isGone: Boolean,
    onOpenPunctuality: ((routeId: String, stopId: String) -> Unit)? = null,
    onClick: () -> Unit,
) {
    val isLive = arrival.status == Arrival.Status.LIVE && !arrival.cancelled
    val isUnconfirmed = arrival.isUnconfirmed(now)
    val patternNum = BusMetadata.pattern(arrival.headsign)
    val displayHeadsign = arrival.headsign.formatDestinationHeadsign(patternNum != null)

    val punctMatch = if (preferences.showDelayDetails && !isGone && !arrival.cancelled) {
        punctuality.match(
            route = arrival.routeId,
            stop = stopId,
            at = arrival.scheduled,
            zoneId = timeText.zoneId,
        )
    } else {
        null
    }

    // 90% punctuality window for live or scheduled arrival
    val windowLabel: String? = if (preferences.showDelayDetails && !isGone && !arrival.cancelled) {
        val leadSeconds = (arrival.expected.epochSecond - now.epochSecond).toDouble()
        val predWin = if (isLive && leadSeconds > 60.0) {
            punctuality.window(leadSeconds)
        } else {
            null
        }
        if (predWin != null) {
            val earliest = arrival.expected.plusSeconds(predWin.earliest.toLong())
            val latest = arrival.expected.plusSeconds(predWin.latest.toLong())
            "90%: ${TimeText.minuteRange(earliest, latest, now)}"
        } else if (punctMatch != null) {
            val earliest = arrival.scheduled.plusSeconds(punctMatch.cell.p10.toLong())
            val latest = arrival.scheduled.plusSeconds(punctMatch.cell.p90.toLong())
            "Usual: ${timeText.clockRange(earliest, latest)}"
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
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                                .background(Color(0xFF16A34A)),
                        )
                        val delayText = TimeText.delay(arrival.delay) ?: stringResource(R.string.arrival_live)
                        val delaySec = arrival.delay ?: 0
                        val delayColor = when {
                            delaySec > 300 -> Color(0xFFDC2626)
                            delaySec < -120 -> Color(0xFF2563EB)
                            else -> Color(0xFF16A34A)
                        }
                        Text(
                            text = delayText,
                            style = MaterialTheme.typography.labelSmall,
                            color = delayColor,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (preferences.showScheduledTimes || abs(delaySec) >= 60) {
                            Text(
                                text = "\u00B7 sched ${timeText.clock(arrival.scheduled)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    isUnconfirmed -> {
                        val minsAgo = abs(arrival.minutes(now)).coerceAtLeast(1)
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

            if (windowLabel != null) {
                ReliabilityRow(
                    label = windowLabel,
                    earlyShare = punctMatch?.cell?.earlyShare?.toFloat(),
                    onTimeShare = punctMatch?.cell?.onTimeShare?.toFloat(),
                    lateShare = punctMatch?.cell?.lateShare?.toFloat(),
                    onClick = if (onOpenPunctuality != null && punctMatch != null) {
                        { onOpenPunctuality(arrival.routeId, stopId) }
                    } else {
                        null
                    },
                )
            }
        }

        Spacer(modifier = Modifier.width(8.dp))

        // Right-aligned primary time / countdown
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = timeText.arrival(arrival, now),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (isLive) FontWeight.Bold else FontWeight.Normal,
                color = when {
                    arrival.cancelled -> MaterialTheme.colorScheme.error
                    isLive -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurface
                },
            )
            if (isLive) {
                Text(
                    text = timeText.clock(arrival.expected),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ReliabilityRow(
    label: String,
    earlyShare: Float?,
    onTimeShare: Float?,
    lateShare: Float?,
    onClick: (() -> Unit)?,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .padding(top = 3.dp)
            .clip(RoundedCornerShape(6.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 2.dp, horizontal = 2.dp),
    ) {
        if (earlyShare != null && onTimeShare != null && lateShare != null) {
            val total = (earlyShare + onTimeShare + lateShare).coerceAtLeast(0.01f)
            Row(
                modifier = Modifier
                    .width(42.dp)
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
            ) {
                if (earlyShare > 0.01f) {
                    Box(
                        modifier = Modifier
                            .weight(earlyShare / total)
                            .fillMaxHeight()
                            .background(Color(0xFF2563EB)),
                    )
                }
                if (onTimeShare > 0.01f) {
                    Box(
                        modifier = Modifier
                            .weight(onTimeShare / total)
                            .fillMaxHeight()
                            .background(Color(0xFF16A34A)),
                    )
                }
                if (lateShare > 0.01f) {
                    Box(
                        modifier = Modifier
                            .weight(lateShare / total)
                            .fillMaxHeight()
                            .background(Color(0xFFEA580C)),
                    )
                }
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (onClick != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
