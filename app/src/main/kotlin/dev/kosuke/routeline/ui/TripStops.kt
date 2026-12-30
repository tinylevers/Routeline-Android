package dev.kosuke.routeline.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.TripStopEta
import dev.kosuke.routeline.support.TimeText
import kotlin.math.abs
import kotlin.math.roundToInt

/** Which of the rider's choices about delays and timetable times a stop row follows. */
internal data class DelayDetail(val showDelay: Boolean, val showScheduled: Boolean)

/**
 * One stop of a trip: its name, a time and, for a bus that reports, how far it is from the timetable. A stop the bus has
 * passed is greyed out and says nothing about delay.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TripStopRow(
    eta: TripStopEta,
    stopName: String,
    detail: DelayDetail,
    timeText: TimeText,
    onClick: () -> Unit,
) {
    // With timetable times on, the time at the right is the timetable's; how far the bus is from it, and when it now
    // expects to arrive, are written under the stop's name instead of replacing it.
    val detailed = detail.showDelay && detail.showScheduled
    val large = LocalDensity.current.fontScale >= 1.5f
    val delay = eta.predicted?.let { (it.epochSecond - eta.scheduled.epochSecond).toDouble().roundToInt() }
    val delayLabel = if (!eta.passed && !eta.skipped && detail.showDelay) localizedDelay(delay) else null
    // A stop the bus will skip keeps the timetable's time, struck out.
    val skipped = eta.skipped && !eta.passed
    val time = timeText.clock(if (detailed || eta.passed || eta.skipped) eta.scheduled else eta.expected)
    val timeDecoration = if (skipped) TextDecoration.LineThrough else null
    val passedDescription = stringResource(R.string.trip_stop_passed)

    val name: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier = modifier) {
            Text(
                text = stopName,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = if (large) Int.MAX_VALUE else 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (skipped) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(
                        Icons.Default.Block,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = stringResource(R.string.arrival_not_stopping),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            if (delayLabel != null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = delayLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = (if (detailed) StatusColors.delay(delay) else null)
                            ?: MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (detailed && abs(delay ?: 0) >= 60) {
                        Text(
                            text = "\u00B7 " + stringResource(R.string.trip_stop_expected, timeText.clock(eta.expected)),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
    val row = Modifier
        .fillMaxWidth()
        .clickable(onClick = onClick)
        .alpha(if (eta.passed) 0.55f else 1f)
        .padding(horizontal = 16.dp, vertical = 10.dp)
        .semantics(mergeDescendants = true) {
            if (eta.passed) stateDescription = passedDescription
        }

    if (large) {
        Column(modifier = row, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            name(Modifier)
            Text(
                time,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                textDecoration = timeDecoration,
            )
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = row) {
            name(Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Text(
                time,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                textDecoration = timeDecoration,
            )
        }
    }
}

/** The row to put at the top of a trip's stops: the last one passed, so that the next is just below it. */
internal fun anchorStopIndex(stops: List<TripStopEta>): Int {
    val next = stops.indexOfFirst { !it.passed }
    return if (next < 0) stops.lastIndex.coerceAtLeast(0) else (next - 1).coerceAtLeast(0)
}
