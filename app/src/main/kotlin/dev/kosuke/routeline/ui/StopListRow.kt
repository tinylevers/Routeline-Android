package dev.kosuke.routeline.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.kosuke.routeline.R
import dev.kosuke.routeline.map.MapOverlay
import dev.kosuke.routeline.map.MapOverlayData
import dev.kosuke.routeline.support.Preferences

/** The routes that call at a stop and are not hidden, in the map's order. */
internal fun MapOverlay.visibleRoutesAt(stopId: String, preferences: Preferences): List<String> =
    network.routesByStop[stopId].orEmpty().filterNot { it in preferences.hiddenRoutes }

/** A bus stop in a list: its name and routes, the side of the street and the number on the sign. */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun StopListRow(
    stop: MapOverlayData.StopInfo,
    overlay: MapOverlay,
    preferences: Preferences,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
) {
    // With large text the way the stop faces and its number go under the name instead of squeezing beside it.
    val large = LocalDensity.current.fontScale >= 1.5f
    val names: @Composable (Modifier) -> Unit = { column ->
        Column(modifier = column, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(stop.name, style = MaterialTheme.typography.bodyLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (routeId in overlay.visibleRoutesAt(stop.id, preferences).take(8)) {
                    RouteBadge(routeId = routeId, overlay = overlay, palette = preferences.routePalette, compact = true)
                }
            }
        }
    }
    val sideAndCode: @Composable () -> Unit = {
        Column(
            horizontalAlignment = if (large) Alignment.Start else Alignment.End,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val side = localizedBound(stop.facing)
            if (side != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        compassArrow(stop.facing),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(side, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (stop.code.isNotEmpty()) {
                Text(
                    stringResource(R.string.stop_code_format, stop.code),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = onLongClickLabel)
            .heightIn(min = 48.dp)
            .padding(horizontal = 4.dp, vertical = 8.dp),
    ) {
        Icon(
            Icons.Default.DirectionsBus,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(10.dp))
        if (large) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                names(Modifier)
                sideAndCode()
            }
        } else {
            names(Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            sideAndCode()
        }
    }
}
