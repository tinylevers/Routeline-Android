package dev.kosuke.routeline.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.AltRoute
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kosuke.routeline.R
import dev.kosuke.routeline.map.MapOverlay
import dev.kosuke.routeline.map.MapOverlayData
import dev.kosuke.routeline.state.DockedJourney
import dev.kosuke.routeline.support.RouteColors
import dev.kosuke.routeline.support.RoutePalette
import dev.kosuke.routeline.support.TimeText
import dev.kosuke.routeline.support.prettyHeadsign
import kotlin.math.roundToInt

/**
 * A route's short name on its colour. The quiet palette greys the lines on the map, but badges keep the agency colour so
 * that routes stay recognisable.
 */
@Composable
fun RouteBadge(
    routeId: String,
    overlay: MapOverlay?,
    modifier: Modifier = Modifier,
    palette: RoutePalette = RoutePalette.AGENCY,
    compact: Boolean = false,
) {
    val routeInfo: MapOverlayData.RouteInfo? = overlay?.routes?.get(routeId)
    val shortName = routeInfo?.shortName ?: routeId.ifEmpty { "!" }
    val fillArgb = RouteColors.parseHex(
        RouteColors.fillHex(
            routeId = routeId,
            agencyColorHex = routeInfo?.colorHex ?: RouteColors.DEFAULT_HEX,
            palette = if (palette == RoutePalette.QUIET) RoutePalette.AGENCY else palette,
            orderedRouteIds = overlay?.orderedRoutes?.map { it.id }.orEmpty(),
        ),
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(if (compact) 6.dp else 8.dp))
            .background(Color(fillArgb))
            .defaultMinSize(minWidth = if (compact) 24.dp else 34.dp, minHeight = if (compact) 20.dp else 28.dp)
            .padding(horizontal = if (compact) 6.dp else 9.dp),
    ) {
        Text(
            text = shortName,
            color = Color(RouteColors.textOn(fillArgb)),
            fontWeight = FontWeight.Bold,
            fontSize = if (compact) 12.sp else 15.sp,
            maxLines = 1,
        )
    }
}

/**
 * What the rider put away, waiting at the bottom right of the map: the bus, the stop and the journey they were looking at.
 * A tap (or a swipe up) brings its sheet back and the cross lets go of it. They are stacked, so even all three leave the
 * map free.
 */
@Composable
fun Dock(
    dockedStop: MapOverlayData.StopInfo?,
    dockedVehicleId: String?,
    dockedVehicleRouteId: String?,
    dockedVehicleHeadsign: String?,
    dockedVehicleDelaySeconds: Double?,
    overlay: MapOverlay?,
    palette: RoutePalette,
    timeText: TimeText,
    onReopenStop: () -> Unit,
    onCloseStop: () -> Unit,
    onReopenBus: () -> Unit,
    onCloseBus: () -> Unit,
    modifier: Modifier = Modifier,
    dockedJourney: DockedJourney? = null,
    onReopenJourney: () -> Unit = {},
    onCloseJourney: () -> Unit = {},
) {
    if (dockedStop == null && dockedVehicleId == null && dockedJourney == null) return

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.End,
        modifier = modifier,
    ) {
        if (dockedVehicleId != null) {
            val details = listOfNotNull(
                stringResource(R.string.dock_bus_number, dockedVehicleId),
                localizedDelay(dockedVehicleDelaySeconds?.roundToInt()),
            )
            DockChip(
                title = dockedVehicleHeadsign?.takeIf { it.isNotBlank() }?.prettyHeadsign()
                    ?: stringResource(R.string.bus_not_on_trip),
                subtitle = details.joinToString(" \u00B7 "),
                closeLabel = stringResource(R.string.dock_close_bus),
                onOpen = onReopenBus,
                onClose = onCloseBus,
            ) {
                if (dockedVehicleRouteId.isNullOrBlank()) {
                    DockIcon(Icons.Default.DirectionsBus, MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    RouteBadge(routeId = dockedVehicleRouteId, overlay = overlay, palette = palette, compact = true)
                }
            }
        }
        if (dockedStop != null) {
            val details = listOfNotNull(
                localizedBound(dockedStop.facing),
                dockedStop.code.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.stop_code_format, it) },
            )
            DockChip(
                title = dockedStop.name,
                subtitle = details.joinToString(" \u00B7 "),
                closeLabel = stringResource(R.string.dock_close_stop),
                onOpen = onReopenStop,
                onClose = onCloseStop,
            ) { DockIcon(Icons.Default.Place, MaterialTheme.colorScheme.primary) }
        }
        if (dockedJourney != null) {
            val journey = dockedJourney.journey
            DockChip(
                title = "${timeText.clock(journey.departure)} \u2192 ${timeText.clock(journey.arrival)}",
                subtitle = stringResource(R.string.dock_show_journey),
                closeLabel = stringResource(R.string.dock_close_journey),
                onOpen = onReopenJourney,
                onClose = onCloseJourney,
            ) { DockIcon(Icons.AutoMirrored.Filled.AltRoute, MaterialTheme.colorScheme.primary) }
        }
    }
}

@Composable
private fun DockIcon(icon: ImageVector, tint: Color) {
    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
}

/** One item of the dock: what it is (an icon or badge), a title and a line under it. */
@Composable
private fun DockChip(
    title: String,
    subtitle: String,
    closeLabel: String,
    onOpen: () -> Unit,
    onClose: () -> Unit,
    icon: @Composable () -> Unit,
) {
    val hint = stringResource(R.string.dock_show_again)
    Surface(
        shape = RoundedCornerShape(16.dp),
        tonalElevation = 6.dp,
        shadowElevation = 4.dp,
        modifier = Modifier
            .widthIn(max = 290.dp)
            // Swiping a chip up brings its sheet back, like pulling up a sheet.
            .pointerInput(onOpen) {
                var dragged = 0f
                detectVerticalDragGestures(
                    onDragStart = { dragged = 0f },
                    onDragEnd = { if (dragged < -30.dp.toPx()) onOpen() },
                ) { _, amount -> dragged += amount }
            },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .weight(1f, fill = false)
                    .clickable(onClickLabel = hint, onClick = onOpen)
                    .semantics(mergeDescendants = true) {}
                    .padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
            ) {
                icon()
                Column(modifier = Modifier.weight(1f, fill = false)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (subtitle.isNotEmpty()) {
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Icon(
                    Icons.Default.ExpandLess,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
            IconButton(onClick = onClose) {
                Icon(
                    Icons.Default.Close,
                    contentDescription = closeLabel,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}
