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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.kosuke.routeline.support.RegionUnits
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.Journey
import dev.kosuke.routeline.core.JourneyLeg
import dev.kosuke.routeline.core.Stopover
import dev.kosuke.routeline.map.MapOverlay
import dev.kosuke.routeline.plan.JourneySummaryFormatter
import dev.kosuke.routeline.support.RoutePalette
import dev.kosuke.routeline.support.TimeText
import dev.kosuke.routeline.support.localizedStrings
import dev.kosuke.routeline.support.prettyHeadsign

/**
 * Detailed itinerary view for a planned [Journey] with step-by-step walk/ride/stopover legs,
 * "Show on map" overlay projection, Share intent, and local departure reminder scheduling.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun JourneySheet(
    journey: Journey,
    fromLabel: String,
    toLabel: String,
    overlay: MapOverlay?,
    timeText: TimeText,
    palette: RoutePalette,
    isDark: Boolean,
    isReminderSet: Boolean,
    onShowOnMap: () -> Unit,
    onToggleReminder: () -> Boolean,
    onEnsureNotificationPermission: (onGranted: () -> Unit) -> Unit,
    onSelectStop: (String) -> Unit,
    onMinimize: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var reminderWarning by remember(journey.id) { mutableStateOf(false) }
    val stopoversByLeg = remember(journey) { journey.stopovers.groupBy { it.afterLeg } }

    Column(modifier = modifier.fillMaxSize()) {
        // Header
        Row(
            verticalAlignment = Alignment.Top,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "$fromLabel \u2192 $toLabel",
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
                    Text(
                        text = timeText.clockRange(journey.departure, journey.arrival),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "\u00B7 ${localizedDuration(journey.durationSeconds)}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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

        // Action bar
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            Button(
                onClick = onShowOnMap,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Icon(Icons.Default.Map, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.journey_show_on_map))
            }

            OutlinedButton(
                onClick = {
                    val shareLines = JourneySummaryFormatter.lines(
                        journey = journey,
                        from = fromLabel,
                        to = toLabel,
                        timeText = timeText,
                        routeName = { rId -> overlay?.routes?.get(rId)?.shortName ?: rId },
                        strings = context.localizedStrings(),
                        imperialUnits = RegionUnits.imperial,
                    ).joinToString("\n")
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, shareLines)
                    }
                    runCatching {
                        context.startActivity(Intent.createChooser(sendIntent, null))
                    }
                },
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.journey_share))
            }

            OutlinedButton(
                onClick = {
                    if (isReminderSet) {
                        onToggleReminder()
                        reminderWarning = false
                    } else {
                        onEnsureNotificationPermission {
                            val scheduled = onToggleReminder()
                            reminderWarning = !scheduled
                        }
                    }
                },
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Icon(
                    imageVector = if (isReminderSet) {
                        Icons.Default.NotificationsActive
                    } else {
                        Icons.Default.NotificationsNone
                    },
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    stringResource(
                        if (isReminderSet) R.string.journey_reminder_set else R.string.journey_remind_me,
                    ),
                )
            }
        }

        if (reminderWarning) {
            Text(
                text = stringResource(R.string.journey_reminder_too_late),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
            )
        }

        HorizontalDivider(modifier = Modifier.padding(top = 4.dp))

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            for (index in journey.legs.indices) {
                val leg = journey.legs[index]
                item(key = "leg-$index") {
                    when (leg) {
                        is JourneyLeg.Walk -> WalkLegRow(leg = leg, timeText = timeText, onSelectStop = onSelectStop)
                        is JourneyLeg.Ride -> RideLegRow(
                            leg = leg,
                            overlay = overlay,
                            timeText = timeText,
                            palette = palette,
                            isDark = isDark,
                            onSelectStop = onSelectStop,
                        )
                    }
                }
                val stays = stopoversByLeg[index].orEmpty()
                for ((sIdx, stay) in stays.withIndex()) {
                    item(key = "stay-$index-$sIdx") {
                        StopoverCard(stay = stay, timeText = timeText)
                    }
                }
            }
        }
    }
}

@Composable
private fun WalkLegRow(
    leg: JourneyLeg.Walk,
    timeText: TimeText,
    onSelectStop: (String) -> Unit,
) {
    val walk = leg.leg
    val dur = localizedDuration((walk.end.epochSecond - walk.start.epochSecond).toDouble().coerceAtLeast(60.0))
    val dist = TimeText.distance(walk.meters, RegionUnits.imperial)
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {},
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(12.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.DirectionsWalk,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.journey_walk_leg, dist, dur),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = walk.to.name,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable(enabled = walk.to.stopId != null) {
                        walk.to.stopId?.let(onSelectStop)
                    },
                )
            }
            Text(
                text = timeText.clockRange(walk.start, walk.end),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RideLegRow(
    leg: JourneyLeg.Ride,
    overlay: MapOverlay?,
    timeText: TimeText,
    palette: RoutePalette,
    isDark: Boolean,
    onSelectStop: (String) -> Unit,
) {
    val ride = leg.leg
    val delayMark = ride.delay?.let { TimeText.delayMark(it) }

    Surface(
        shape = RoundedCornerShape(14.dp),
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RouteBadge(
                    routeId = ride.routeId,
                    overlay = overlay,
                    palette = palette,
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = ride.headsign.prettyHeadsign(),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (ride.isLive) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF16A34A)),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                }
                if (delayMark != null) {
                    Text(
                        text = delayMark.text,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (delayMark.minutes > 0) Color(0xFFDC2626) else Color(0xFF2563EB),
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = ride.fromStop.stopId != null) {
                        ride.fromStop.stopId?.let(onSelectStop)
                    },
            ) {
                Text(
                    text = timeText.clock(ride.depart),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.width(74.dp),
                )
                Text(
                    text = ride.fromStop.name,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
            }

            Text(
                text = "${pluralStringResource(R.plurals.journey_ride_stops, ride.stopCount, ride.stopCount)} \u00B7 ${localizedDuration((ride.arrive.epochSecond - ride.depart.epochSecond).toDouble())}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 74.dp),
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = ride.toStop.stopId != null) {
                        ride.toStop.stopId?.let(onSelectStop)
                    },
            ) {
                Text(
                    text = timeText.clock(ride.arrive),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.width(74.dp),
                )
                Text(
                    text = ride.toStop.name,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun StopoverCard(
    stay: Stopover,
    timeText: TimeText,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(12.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Timer,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stay.place.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(R.string.journey_stopover_stay, localizedDuration(stay.durationSeconds)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            Text(
                text = timeText.clockRange(stay.arrive, stay.leave),
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}
