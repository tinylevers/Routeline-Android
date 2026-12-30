package dev.kosuke.routeline.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.Schedule
import dev.kosuke.routeline.core.TripStopEta
import dev.kosuke.routeline.map.MapOverlay
import dev.kosuke.routeline.support.Preferences
import dev.kosuke.routeline.support.TimeText
import dev.kosuke.routeline.support.prettyHeadsign
import java.time.Instant

/**
 * One trip that no bus is reporting on (yet): all its stops with the timetable's times, first to last. It opens from a row
 * of the stop board that has no bus; a bus that turns up makes it the bus's sheet.
 */
@Composable
fun TripSheet(
    tripId: String,
    schedule: Schedule?,
    overlay: MapOverlay?,
    tripStops: List<TripStopEta>,
    returnToStopId: String?,
    now: Instant,
    timeText: TimeText,
    preferences: Preferences,
    cancelled: Boolean,
    onBackToStop: (String) -> Unit,
    onSelectStop: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val trip = schedule?.trips?.get(tripId)
    if (trip == null) {
        UnavailableNotice(stringResource(R.string.trip_missing), onClose, modifier)
        return
    }
    val listState = rememberLazyListState()
    LaunchedEffect(tripId, tripStops.size) {
        if (tripStops.isNotEmpty()) listState.scrollToItem(anchorStopIndex(tripStops))
    }

    val first = tripStops.firstOrNull()
    val minutesAgo = first?.let { ((now.epochSecond - it.scheduled.epochSecond) / 60L).toInt() }
    val status = when {
        minutesAgo == null -> stringResource(R.string.trip_timetable_only)
        minutesAgo >= 1 -> stringResource(R.string.trip_no_bus_seen, minutesAgo)
        else -> stringResource(R.string.trip_untracked_notice)
    }
    val large = LocalDensity.current.fontScale >= 1.5f
    val detail = DelayDetail(preferences.showDelayDetails, preferences.showScheduledTimes)

    val titles: @Composable (Modifier) -> Unit = { column ->
        Column(modifier = column, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = trip.headsign.prettyHeadsign(),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = if (large) 4 else 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            val statusColor =
                if (cancelled) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (cancelled) Icons.Default.Cancel else Icons.Default.Schedule,
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (cancelled) stringResource(R.string.arrival_cancelled) else status,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = if (cancelled) FontWeight.SemiBold else null,
                    color = statusColor,
                )
            }
            if (trip.directionName.isNotEmpty()) {
                Text(
                    text = localizedDirectionName(trip.directionName),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    val close: @Composable () -> Unit = {
        IconButton(onClick = onClose) {
            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_close))
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
            // With large text the badge and the close button share a row, and the name and the status have the whole width.
            if (large) {
                Row(verticalAlignment = Alignment.Top) {
                    RouteBadge(routeId = trip.routeId, overlay = overlay, palette = preferences.routePalette)
                    Spacer(Modifier.weight(1f))
                    close()
                }
                titles(Modifier)
            } else {
                Row(verticalAlignment = Alignment.Top) {
                    RouteBadge(routeId = trip.routeId, overlay = overlay, palette = preferences.routePalette)
                    Spacer(Modifier.width(12.dp))
                    titles(Modifier.weight(1f))
                    close()
                }
            }
            if (returnToStopId != null) {
                BackToStopButton(overlay?.stops?.get(returnToStopId)?.name) { onBackToStop(returnToStopId) }
            }
        }

        HorizontalDivider()

        LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 24.dp), modifier = Modifier.fillMaxSize()) {
            if (tripStops.isEmpty()) {
                item(key = "no-stops") { SheetNote(stringResource(R.string.trip_no_stops)) }
            }
            itemsIndexed(tripStops, key = { _, stop -> "trip-stop-${stop.sequence}" }) { _, eta ->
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

/** A way back to the stop whose board this bus or trip was opened from. */
@Composable
internal fun BackToStopButton(stopName: String?, onClick: () -> Unit) {
    TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 0.dp)) {
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = null, modifier = Modifier.size(18.dp))
        Text(
            text = if (stopName != null) {
                stringResource(R.string.action_back_to_stop_named, stopName)
            } else {
                stringResource(R.string.action_back_to_stop)
            },
        )
    }
}

/** A grey line of explanation inside a sheet's list. */
@Composable
internal fun SheetNote(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
    )
}

/** What a sheet shows when the bus or trip it was opened for is not there any more. */
@Composable
internal fun UnavailableNotice(title: String, onClose: () -> Unit, modifier: Modifier = Modifier) {
    Box(contentAlignment = Alignment.Center, modifier = modifier.fillMaxSize().padding(24.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(
                Icons.Default.DirectionsBus,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(40.dp),
            )
            Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            TextButton(onClick = onClose) { Text(stringResource(R.string.action_close)) }
        }
    }
}
