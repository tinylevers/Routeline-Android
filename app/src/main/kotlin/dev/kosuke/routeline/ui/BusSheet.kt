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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.NextTrip
import dev.kosuke.routeline.core.Schedule
import dev.kosuke.routeline.core.ServiceAlert
import dev.kosuke.routeline.core.TripStopEta
import dev.kosuke.routeline.core.VehicleSample
import dev.kosuke.routeline.map.BusMetadata
import dev.kosuke.routeline.map.MapOverlay
import dev.kosuke.routeline.support.RoutePalette
import dev.kosuke.routeline.support.TimeText
import dev.kosuke.routeline.support.formatDestinationHeadsign
import dev.kosuke.routeline.support.prettyHeadsign
import dev.kosuke.routeline.support.safeSecondsBetween
import java.time.Instant
import kotlin.math.roundToInt

/**
 * Bus detail sheet displaying route badge (or `!` idle badge), headsign, Bus ID, GPS report age,
 * live delay, Next Trip assignment, off-route detour notice, and full trip stops auto-scrolled
 * to the last passed stop.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BusSheet(
    vehicleId: String,
    vehicle: VehicleSample?,
    schedule: Schedule?,
    overlay: MapOverlay?,
    delaySeconds: Double?,
    nextTrip: NextTrip?,
    isOffRoute: Boolean,
    alerts: List<ServiceAlert>,
    tripStops: List<TripStopEta>,
    returnToStopId: String?,
    now: Instant,
    timeText: TimeText,
    palette: RoutePalette,
    isDark: Boolean,
    onBackToStop: (String) -> Unit,
    onSelectStop: (String) -> Unit,
    onMinimize: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val trip = vehicle?.tripId?.takeIf { it.isNotEmpty() }?.let { schedule?.trips?.get(it) }
    val routeId = (trip?.routeId ?: vehicle?.routeId).orEmpty()
    val headsign = trip?.headsign.orEmpty()
    val patternNum = BusMetadata.pattern(headsign)
    // The bus can drop out of the feed while its sheet is open.
    val isGone = vehicle == null
    val isIdle = isGone || vehicle?.tripId.isNullOrBlank()
    val finiteDelay = delaySeconds?.takeIf { it.isFinite() }
    val delayText = localizedDelay(finiteDelay?.roundToInt())

    val listState = rememberLazyListState()
    val prefixItems = (if (isOffRoute) 1 else 0) +
        alerts.size +
        (if (isIdle && !isGone) 1 else 0) +
        (if (nextTrip != null) 1 else 0) +
        (if (tripStops.isNotEmpty()) 1 else 0)
    LaunchedEffect(vehicle?.tripId, tripStops.size, prefixItems) {
        val lastPassedIdx = tripStops.indexOfLast { it.passed }
        if (lastPassedIdx > 0) {
            listState.scrollToItem(prefixItems + lastPassedIdx)
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        if (returnToStopId != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
            ) {
                TextButton(onClick = { onBackToStop(returnToStopId) }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = null,
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(text = stringResource(R.string.action_back_to_stop))
                }
            }
        }

        // Header
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            RouteBadge(
                routeId = if (isIdle) "!" else routeId,
                overlay = overlay,
                palette = palette,
                isDark = isDark,
                patternSuffix = patternNum,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isGone) {
                        stringResource(R.string.bus_gone_title)
                    } else if (isIdle) {
                        stringResource(R.string.bus_idle_title)
                    } else {
                        headsign.formatDestinationHeadsign(patternNum != null)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.bus_id_format, vehicle?.label?.ifBlank { vehicleId } ?: vehicleId),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (vehicle?.timestamp != null) {
                        BusAgeText(timestamp = vehicle.timestamp!!, fallbackNow = now)
                    }
                    if (delayText != null) {
                        val d = delaySeconds ?: 0.0
                        val delayColor = when {
                            d > 300.0 -> Color(0xFFDC2626)
                            d < -120.0 -> Color(0xFF2563EB)
                            else -> Color(0xFF16A34A)
                        }
                        Text(
                            text = "\u00B7 $delayText",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = delayColor,
                        )
                    }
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

        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(bottom = 24.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (isOffRoute) {
                item(key = "off-route-notice") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFFFEF3C7))
                            .padding(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            tint = Color(0xFFB45309),
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = stringResource(R.string.bus_off_route_notice),
                            style = MaterialTheme.typography.labelLarge,
                            color = Color(0xFF92400E),
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            if (alerts.isNotEmpty()) {
                itemsIndexed(alerts, key = { _, a -> "bus-alert-${a.id}" }) { _, alert ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f))
                            .padding(10.dp),
                    ) {
                        Text(
                            text = alert.header.ifBlank { stringResource(R.string.service_alert_fallback) },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        if (alert.detail.isNotBlank()) {
                            Text(
                                text = alert.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            if (isIdle && !isGone) {
                item(key = "idle-notice") {
                    Text(
                        text = stringResource(R.string.bus_idle_notice),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            }

            if (nextTrip != null) {
                item(key = "next-trip-card") {
                    val firstStopName = overlay?.stops?.get(nextTrip.firstStopId)?.name ?: nextTrip.firstStopId
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f))
                            .padding(12.dp),
                    ) {
                        RouteBadge(
                            routeId = nextTrip.routeId,
                            overlay = overlay,
                            palette = palette,
                            isDark = isDark,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${stringResource(R.string.bus_next_trip_title)}: ${nextTrip.headsign.prettyHeadsign()}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "$firstStopName \u00B7 ${timeText.clock(nextTrip.departure)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    }
                }
            }

            if (tripStops.isNotEmpty()) {
                item(key = "stops-heading") {
                    Text(
                        text = stringResource(R.string.bus_stops_heading),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }

                itemsIndexed(tripStops, key = { _, s -> "stop-${s.sequence}" }) { index, eta ->
                    val stopInfo = overlay?.stops?.get(eta.stopId)
                    val isNextStop = !eta.passed && (index == 0 || tripStops[index - 1].passed)
                    TripStopRow(
                        eta = eta,
                        stopName = stopInfo?.name ?: eta.stopId,
                        isNextStop = isNextStop,
                        timeText = timeText,
                        onClick = { onSelectStop(eta.stopId) },
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                    )
                }
            }
        }
    }
}

@Composable
internal fun TripStopRow(
    eta: TripStopEta,
    stopName: String,
    isNextStop: Boolean,
    timeText: TimeText,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .alpha(if (eta.passed) 0.48f else 1.0f)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(if (isNextStop) 11.dp else 8.dp)
                .clip(CircleShape)
                .background(
                    when {
                        isNextStop -> MaterialTheme.colorScheme.primary
                        eta.passed -> MaterialTheme.colorScheme.outline
                        else -> MaterialTheme.colorScheme.secondary
                    },
                ),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = stopName,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (isNextStop) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = timeText.clock(eta.expected),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (eta.predicted != null) FontWeight.Bold else FontWeight.Normal,
            color = if (eta.predicted != null) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

@Composable
private fun BusAgeText(timestamp: Instant, fallbackNow: Instant) {
    var tick by remember(timestamp) { mutableLongStateOf(0L) }
    LaunchedEffect(timestamp) {
        while (isActive) {
            delay(1_000L)
            tick++
        }
    }
    val ageSec = remember(timestamp, fallbackNow, tick) {
        val ref = Instant.now().let { current -> if (current.isAfter(fallbackNow)) current else fallbackNow }
        safeSecondsBetween(timestamp, ref).takeIf { it.isFinite() }?.coerceAtLeast(0.0)?.roundToInt()
    }
    if (ageSec != null) {
        Text(
            text = "\u00B7 ${stringResource(R.string.bus_age_seconds_ago, ageSec)}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
