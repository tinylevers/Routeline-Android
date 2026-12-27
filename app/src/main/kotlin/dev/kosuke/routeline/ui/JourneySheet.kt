package dev.kosuke.routeline.ui

import android.content.Intent
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.Journey
import dev.kosuke.routeline.core.JourneyLeg
import dev.kosuke.routeline.core.PlanPoint
import dev.kosuke.routeline.core.RideLeg
import dev.kosuke.routeline.core.Stopover
import dev.kosuke.routeline.core.PunctualityTable
import dev.kosuke.routeline.map.MapOverlay
import dev.kosuke.routeline.plan.JourneySummaryFormatter
import dev.kosuke.routeline.support.RegionUnits
import dev.kosuke.routeline.support.RoutePalette
import dev.kosuke.routeline.support.TimeText
import dev.kosuke.routeline.support.localizedStrings
import dev.kosuke.routeline.support.prettyHeadsign
import kotlin.math.roundToInt

private const val TIGHT_TRANSFER_SECONDS = 180L
private const val OFTEN_LATE_SHARE = 0.25
private const val SOMETIMES_EARLY_SHARE = 0.2

private val StayPurple = Color(0xFF9333EA)

/** A planned journey step by step, with the map, a share sheet and a reminder before leaving. */
@Composable
fun JourneySheet(
    journey: Journey,
    fromLabel: String,
    toLabel: String,
    overlay: MapOverlay?,
    punctuality: PunctualityTable,
    timeText: TimeText,
    palette: RoutePalette,
    reminderLeadMinutes: Int,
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
    var tooLate by remember(journey.id) { mutableStateOf(false) }

    // A stop is named with the side of the street it is on, as on its sheet.
    val points = journey.legs.flatMap {
        when (it) {
            is JourneyLeg.Walk -> listOf(it.leg.from, it.leg.to)
            is JourneyLeg.Ride -> listOf(it.leg.fromStop, it.leg.toStop)
        }
    }
    val titles = mutableMapOf<String, String>()
    for (point in points) {
        val id = point.stopId ?: continue
        val side = localizedBound(overlay?.stops?.get(id)?.facing) ?: continue
        titles[id] = "${point.name} ($side)"
    }
    fun title(point: PlanPoint): String = point.stopId?.let { titles[it] } ?: point.name

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.Top,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = localizedDuration(journey.durationSeconds),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = "$fromLabel \u2192 $toLabel",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(
                onClick = {
                    val text = JourneySummaryFormatter.lines(
                        journey = journey,
                        from = fromLabel,
                        to = toLabel,
                        timeText = timeText,
                        routeName = { id -> overlay?.routes?.get(id)?.shortName ?: id },
                        strings = context.localizedStrings(),
                        stopName = ::title,
                        imperialUnits = RegionUnits.imperial,
                    ).joinToString("\n")
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, text)
                    }
                    runCatching { context.startActivity(Intent.createChooser(send, null)) }
                },
            ) {
                Icon(Icons.Default.Share, contentDescription = stringResource(R.string.journey_share))
            }
            IconButton(onClick = onMinimize) {
                Icon(Icons.Default.KeyboardArrowDown, contentDescription = stringResource(R.string.action_minimize))
            }
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_close))
            }
        }
        HorizontalDivider()

        LazyColumn(contentPadding = PaddingValues(16.dp), modifier = Modifier.fillMaxSize()) {
            journey.legs.forEachIndexed { index, leg ->
                val wait = transferWait(journey, index)
                if (wait != null) {
                    item(key = "transfer-$index") { TransferNote(wait) }
                }
                item(key = "leg-$index") {
                    when (leg) {
                        is JourneyLeg.Walk -> StepRow(
                            marker = { StepIcon(Icons.AutoMirrored.Filled.DirectionsWalk, MaterialTheme.colorScheme.onSurfaceVariant) },
                            onClick = leg.leg.to.stopId?.let { id -> { onSelectStop(id) } },
                        ) {
                            val walk = leg.leg
                            val seconds = (walk.end.epochSecond - walk.start.epochSecond).toDouble()
                            Text(
                                stringResource(R.string.journey_walk_to, localizedDuration(seconds), walk.to.name),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Detail(
                                "${TimeText.distance(walk.meters, RegionUnits.imperial)} \u00B7 " +
                                    "${timeText.clock(walk.start)}\u2013${timeText.clock(walk.end)}",
                            )
                        }
                        is JourneyLeg.Ride -> RideStep(
                            ride = leg.leg,
                            overlay = overlay,
                            punctuality = punctuality,
                            timeText = timeText,
                            palette = palette,
                            title = ::title,
                            onSelectStop = onSelectStop,
                        )
                    }
                }
                for ((stayIndex, stay) in journey.stopovers.filter { it.afterLeg == index }.withIndex()) {
                    item(key = "stay-$index-$stayIndex") { StayStep(stay, timeText) }
                }
            }

            item(key = "actions") {
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                ActionRow(Icons.Default.Map, stringResource(R.string.journey_show_on_map), onClick = onShowOnMap)
                when {
                    isReminderSet -> ActionRow(
                        Icons.Default.NotificationsActive,
                        stringResource(R.string.journey_reminder_cancel),
                        color = StatusColors.late,
                        onClick = { onToggleReminder() },
                    )
                    tooLate -> Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Icon(
                            Icons.Default.NotificationsOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Detail(stringResource(R.string.journey_reminder_too_late))
                    }
                    else -> ActionRow(
                        Icons.Default.NotificationsNone,
                        stringResource(R.string.journey_remind_me, reminderLeadMinutes),
                        onClick = { onEnsureNotificationPermission { tooLate = !onToggleReminder() } },
                    )
                }
            }
        }
    }
}

/** Seconds between getting off one bus and the next one leaving, for the transfer into the leg at [index]. */
private fun transferWait(journey: Journey, index: Int): Long? {
    val next = (journey.legs[index] as? JourneyLeg.Ride)?.leg ?: return null
    if (index == 0) return null
    // A stay on the way is not a connection: only rides since the last stay count.
    val since = (journey.stopovers.map { it.afterLeg }.filter { it < index }.maxOrNull() ?: -1) + 1
    if (since >= index || journey.legs.subList(since, index).none { it is JourneyLeg.Ride }) return null
    return next.depart.epochSecond - journey.legs[index - 1].end.epochSecond
}

@Composable
private fun TransferNote(seconds: Long) {
    val color = if (seconds < TIGHT_TRANSFER_SECONDS) StatusColors.late else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(start = 52.dp, top = 4.dp, bottom = 4.dp),
    ) {
        Icon(Icons.Default.SwapHoriz, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
        Text(
            stringResource(R.string.journey_transfer, (seconds / 60.0).roundToInt()),
            style = MaterialTheme.typography.bodySmall,
            color = color,
        )
    }
}

@Composable
private fun RideStep(
    ride: RideLeg,
    overlay: MapOverlay?,
    punctuality: PunctualityTable,
    timeText: TimeText,
    palette: RoutePalette,
    title: (PlanPoint) -> String,
    onSelectStop: (String) -> Unit,
) {
    val name = overlay?.routes?.get(ride.routeId)?.shortName ?: ride.routeId
    StepRow(marker = { RouteBadge(routeId = ride.routeId, overlay = overlay, palette = palette, compact = true) }) {
        Text(
            stringResource(R.string.journey_route_to, name, ride.headsign.prettyHeadsign()),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            stringResource(R.string.journey_board_at, title(ride.fromStop), timeText.clock(ride.depart)),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.clickable(enabled = ride.fromStop.stopId != null) {
                ride.fromStop.stopId?.let(onSelectStop)
            }.padding(vertical = 4.dp),
        )
        Text(
            stringResource(R.string.journey_get_off_at, title(ride.toStop), timeText.clock(ride.arrive)),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.clickable(enabled = ride.toStop.stopId != null) {
                ride.toStop.stopId?.let(onSelectStop)
            }.padding(vertical = 4.dp),
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Detail(pluralStringResource(R.plurals.journey_ride_stops, ride.stopCount, ride.stopCount))
            if (ride.isLive) {
                Note(Icons.Default.Sensors, localizedDelay(ride.delay) ?: stringResource(R.string.label_live), StatusColors.onTime)
            } else {
                Note(Icons.Default.Schedule, stringResource(R.string.label_scheduled), MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        // What this route is usually like at the stop where the rider boards.
        val cell = punctuality.match(ride.routeId, ride.fromStop.stopId, ride.depart, timeText.zoneId)?.cell
        if (cell != null) {
            if (cell.lateShare >= OFTEN_LATE_SHARE) {
                Note(
                    Icons.Default.Schedule,
                    stringResource(R.string.journey_often_late, (cell.lateShare * 100).roundToInt()),
                    StatusColors.late,
                )
            } else if (cell.earlyShare >= SOMETIMES_EARLY_SHARE) {
                Note(
                    Icons.Default.Schedule,
                    stringResource(R.string.journey_sometimes_early, (cell.earlyShare * 100).roundToInt()),
                    StatusColors.early,
                )
            }
        }
    }
}

@Composable
private fun StayStep(stay: Stopover, timeText: TimeText) {
    StepRow(marker = { StepIcon(Icons.Default.Place, StayPurple) }) {
        Text(
            stringResource(R.string.journey_stay_at, stay.place.name),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Detail(
            "${timeText.clock(stay.arrive)}\u2013${timeText.clock(stay.leave)} \u00B7 ${localizedDuration(stay.durationSeconds)}",
        )
    }
}

@Composable
private fun StepRow(marker: @Composable () -> Unit, onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = onClick != null) { onClick?.invoke() }
            .padding(vertical = 8.dp),
    ) {
        Box(modifier = Modifier.width(40.dp)) { marker() }
        Spacer(Modifier.width(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) { content() }
    }
}

@Composable
private fun StepIcon(icon: ImageVector, color: Color) {
    Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
}

@Composable
private fun Detail(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Note(icon: ImageVector, text: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = color)
    }
}

@Composable
private fun ActionRow(icon: ImageVector, text: String, color: Color? = null, onClick: () -> Unit) {
    val tint = color ?: MaterialTheme.colorScheme.primary
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, color = tint, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
    }
}
