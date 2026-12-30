package dev.kosuke.routeline.ui

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.Arrival
import dev.kosuke.routeline.core.ServiceAlert

/** The colours that say how a bus compares with its timetable. */
internal object StatusColors {
    val veryLate = Color(0xFFDC2626)
    val late = Color(0xFFEA580C)
    val early = Color(0xFF2563EB)
    val onTime = Color(0xFF16A34A)

    /**
     * Red when more than five minutes late, orange when late, blue when ahead of the timetable (the bus may be gone
     * before its time), and `null` when close to it.
     */
    fun delay(seconds: Int?): Color? = when {
        seconds == null -> null
        seconds > 300 -> veryLate
        seconds > 90 -> late
        seconds < -90 -> early
        else -> null
    }
}

/** An icon and a few words saying whether a departure is live or only from the timetable. */
@Composable
internal fun LiveStatus(
    arrival: Arrival,
    showDelay: Boolean,
    unconfirmed: Boolean,
    departed: Boolean,
) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val live = stringResource(R.string.arrival_live)
    val (icon, tint, text, textColor) = when {
        arrival.cancelled -> Status(
            Icons.Default.Cancel,
            MaterialTheme.colorScheme.error,
            stringResource(R.string.arrival_cancelled),
            MaterialTheme.colorScheme.error,
        )
        arrival.skipped -> Status(
            Icons.Default.Block,
            MaterialTheme.colorScheme.error,
            stringResource(R.string.arrival_not_stopping),
            MaterialTheme.colorScheme.error,
        )
        departed -> Status(
            Icons.Default.History,
            quiet,
            stringResource(if (arrival.vehicle != null) R.string.status_passed else R.string.status_earlier_timetable),
            quiet,
        )
        arrival.status == Arrival.Status.LIVE -> Status(
            Icons.Default.Sensors,
            StatusColors.onTime,
            if (showDelay) localizedDelay(arrival.delay) ?: live else live,
            (if (showDelay) StatusColors.delay(arrival.delay) else null) ?: quiet,
        )
        unconfirmed -> Status(
            Icons.AutoMirrored.Filled.HelpOutline,
            StatusColors.late,
            stringResource(R.string.status_no_bus_seen),
            StatusColors.late,
        )
        else -> Status(
            Icons.Default.Schedule,
            quiet,
            stringResource(
                if (arrival.vehicle == null) R.string.status_scheduled_no_position else R.string.arrival_scheduled,
            ),
            quiet,
        )
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = textColor)
    }
}

private data class Status(
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val tint: Color,
    val text: String,
    val textColor: Color,
)

/** A service alert such as a detour. The headline always shows; the details open on a tap. */
@Composable
internal fun AlertRow(alert: ServiceAlert, modifier: Modifier = Modifier) {
    var expanded by rememberSaveable(alert.id) { mutableStateOf(false) }
    val context = LocalContext.current
    val hasDetail = alert.detail.isNotBlank()
    val link = alert.url?.trim()?.takeIf { it.startsWith("https://") || it.startsWith("http://") }

    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier
            .fillMaxWidth()
            .then(if (hasDetail) Modifier.clickable { expanded = !expanded } else Modifier)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .semantics(mergeDescendants = true) {},
    ) {
        Icon(Icons.Default.Warning, contentDescription = null, tint = StatusColors.late, modifier = Modifier.size(20.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.weight(1f)) {
            Text(
                text = alert.header.ifBlank { stringResource(R.string.service_alert_fallback) },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            if (expanded && hasDetail) {
                Text(
                    text = alert.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (link != null) {
                    TextButton(
                        onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, link.toUri())) } },
                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.alert_details_link))
                    }
                }
            }
        }
        if (hasDetail) {
            Icon(
                imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = stringResource(R.string.alert_show_details),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
