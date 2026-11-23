package dev.kosuke.routeline.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.Schedule
import dev.kosuke.routeline.core.TripStopEta
import dev.kosuke.routeline.map.BusMetadata
import dev.kosuke.routeline.map.MapOverlay
import dev.kosuke.routeline.support.RoutePalette
import dev.kosuke.routeline.support.TimeText
import dev.kosuke.routeline.support.formatDestinationHeadsign
import java.time.Instant
import kotlin.math.abs

/**
 * Detail sheet for an untracked scheduled trip ("Timetable only · no position yet" or
 * "No bus seen yet · due X min ago").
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
    palette: RoutePalette,
    isDark: Boolean,
    onBackToStop: (String) -> Unit,
    onSelectStop: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val trip = schedule?.trips?.get(tripId)
    val routeId = trip?.routeId.orEmpty()
    val headsign = trip?.headsign.orEmpty()
    val patternNum = BusMetadata.pattern(headsign)

    val firstStop = tripStops.firstOrNull()
    val dueMinutesAgo = firstStop?.let {
        val diff = ((now.epochSecond - it.scheduled.epochSecond) / 60L).toInt()
        if (diff in 1..20) diff else null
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

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            RouteBadge(
                routeId = routeId,
                overlay = overlay,
                palette = palette,
                isDark = isDark,
                patternSuffix = patternNum,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = headsign.formatDestinationHeadsign(patternNum != null),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (dueMinutesAgo != null) {
                        stringResource(R.string.arrival_unconfirmed, abs(dueMinutesAgo))
                    } else {
                        stringResource(R.string.trip_untracked_notice)
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
            contentPadding = PaddingValues(bottom = 24.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "untracked-banner") {
                Text(
                    text = if (dueMinutesAgo != null) {
                        stringResource(R.string.arrival_unconfirmed, abs(dueMinutesAgo))
                    } else {
                        stringResource(R.string.trip_untracked_notice)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                        .padding(10.dp),
                )
            }

            itemsIndexed(tripStops, key = { _, s -> "trip-stop-${s.sequence}" }) { index, eta ->
                val stopInfo = overlay?.stops?.get(eta.stopId)
                val isNext = !eta.passed && (index == 0 || tripStops[index - 1].passed)
                TripStopRow(
                    eta = eta,
                    stopName = stopInfo?.name ?: eta.stopId,
                    isNextStop = isNext,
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
