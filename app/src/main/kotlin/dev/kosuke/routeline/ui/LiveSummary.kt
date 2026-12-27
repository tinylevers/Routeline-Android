package dev.kosuke.routeline.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.ServiceStatusBuilder
import dev.kosuke.routeline.core.VehicleSample
import dev.kosuke.routeline.support.LiveStatusText
import java.time.Instant
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** The time now, once a second, for the ages shown over the map. */
@Composable
internal fun rememberEverySecond(): Instant {
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000L)
            now = Instant.now()
        }
    }
    return now
}

/**
 * The card that opens from the status line: how old the positions are, how many buses are on the road and how many of
 * them are late, on time and early, with a way to refresh and to the service board.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LiveSummary(
    vehicles: List<VehicleSample>,
    vehicleDelays: Map<String, Double>,
    isOffline: Boolean,
    isFailing: Boolean,
    lastAnswerAt: Instant?,
    feedChangedAt: Instant?,
    estimatesPositions: Boolean,
    onRefreshNow: () -> Unit,
    onServiceInfo: () -> Unit,
    onDismiss: () -> Unit,
) {
    val now = rememberEverySecond()
    val age = LiveStatusText.positionAge(vehicles, now)
    var late = 0
    var onTime = 0
    var early = 0
    var unknown = 0
    for (vehicle in vehicles) {
        if (vehicle.tripId.isEmpty()) continue
        val seconds = vehicleDelays[vehicle.id]
        when {
            seconds == null -> unknown++
            seconds > ServiceStatusBuilder.LATE_THRESHOLD -> late++
            seconds < ServiceStatusBuilder.EARLY_THRESHOLD -> early++
            else -> onTime++
        }
    }
    val idle = vehicles.count { it.tripId.isEmpty() }

    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(20.dp), tonalElevation = 6.dp, modifier = Modifier.fillMaxWidth()) {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            ) {
                Row(modifier = Modifier.semantics(mergeDescendants = true) {}) {
                    Text(
                        vehicles.size.toString(),
                        fontSize = 34.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.alignByBaseline(),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        androidx.compose.ui.res.pluralStringResource(R.plurals.info_buses_on_road, vehicles.size),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.alignByBaseline(),
                    )
                }
                if (idle > 0) {
                    Note(Icons.Default.ErrorOutline, stringResource(R.string.live_summary_idle, idle), StatusColors.late)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Tile(late, stringResource(R.string.live_summary_late), StatusColors.veryLate, Modifier.weight(1f))
                    Tile(onTime, stringResource(R.string.live_summary_on_time), StatusColors.onTime, Modifier.weight(1f))
                    Tile(early, stringResource(R.string.live_summary_early), StatusColors.early, Modifier.weight(1f))
                    Tile(unknown, stringResource(R.string.info_no_prediction), Color.Gray, Modifier.weight(1f))
                }
                val sinceAnswer = lastAnswerAt?.let { now.epochSecond - it.epochSecond }
                when {
                    isOffline -> Note(Icons.Default.WifiOff, stringResource(R.string.live_summary_offline_note), StatusColors.late)
                    // The phone itself has had no answer for a while (a request that hangs, a connection that is not
                    // getting through).
                    age != null && age > 60 && sinceAnswer != null && sinceAnswer > 25 && !isFailing -> Note(
                        Icons.Default.WifiOff,
                        stringResource(R.string.live_summary_no_answer, sinceAnswer.toInt()),
                        StatusColors.late,
                    )
                    // Not the phone, not the connection: the city's server has not published a newer feed, or published
                    // one whose positions were already old. Asking again cannot help.
                    age != null && age > 60 && feedChangedAt != null && !isFailing -> {
                        val since = (now.epochSecond - feedChangedAt.epochSecond).toInt()
                        val arrived = ((LiveStatusText.positionAge(vehicles, feedChangedAt) ?: age).roundToInt())
                        Note(
                            Icons.Default.HourglassEmpty,
                            stringResource(R.string.live_summary_feed_behind, since, arrived),
                            StatusColors.late,
                        )
                    }
                    age != null -> Text(
                        stringResource(R.string.live_summary_age, age.roundToInt()),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (estimatesPositions) {
                    // The dashes are the only sign that a marker has been moved on from the last report.
                    Text(
                        stringResource(R.string.live_summary_dashed_ring_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FlowRow(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = onRefreshNow) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.live_summary_refresh_now))
                    }
                    TextButton(onClick = onServiceInfo) { Text(stringResource(R.string.info_title)) }
                }
            }
        }
    }
}

@Composable
private fun Note(icon: ImageVector, text: String, color: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = color)
    }
}

@Composable
private fun Tile(number: Int, title: String, color: Color, modifier: Modifier) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(color.copy(alpha = 0.12f))
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 4.dp, vertical = 8.dp),
    ) {
        Text(number.toString(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = color)
        Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
