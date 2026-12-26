package dev.kosuke.routeline.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import dev.kosuke.routeline.support.prettyHeadsign

/**
 * High-contrast pill badge displaying a route's short name using [RouteColors].
 */
@Composable
fun RouteBadge(
    routeId: String,
    overlay: MapOverlay?,
    modifier: Modifier = Modifier,
    palette: RoutePalette = RoutePalette.AGENCY,
    isDark: Boolean = false,
    patternSuffix: String? = null,
) {
    val routeInfo: MapOverlayData.RouteInfo? = overlay?.routes?.get(routeId)
    val shortName = routeInfo?.shortName ?: routeId.ifEmpty { "!" }
    val label = if (!patternSuffix.isNullOrBlank()) "$shortName\u00B7$patternSuffix" else shortName
    val orderedIds = overlay?.orderedRoutes?.map { it.id }.orEmpty()
    val rawFill = RouteColors.parseHex(
        RouteColors.fillHex(
            routeId = routeId,
            agencyColorHex = routeInfo?.colorHex ?: RouteColors.DEFAULT_HEX,
            palette = palette,
            orderedRouteIds = orderedIds,
        ),
    )
    val fillArgb = if (isDark) RouteColors.forDarkMap(rawFill) else rawFill
    val textArgb = RouteColors.textOn(fillArgb)

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color(fillArgb))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = label,
            color = Color(textArgb),
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            maxLines = 1,
        )
    }
}

/**
 * Stacked bottom-right dock chips for minimized Bus and Stop detail sheets.
 */
@Composable
fun Dock(
    dockedStop: MapOverlayData.StopInfo?,
    dockedVehicleId: String?,
    dockedVehicleRouteId: String?,
    dockedVehicleHeadsign: String?,
    overlay: MapOverlay?,
    palette: RoutePalette,
    isDark: Boolean,
    onReopenStop: () -> Unit,
    onCloseStop: () -> Unit,
    onReopenBus: () -> Unit,
    onCloseBus: () -> Unit,
    modifier: Modifier = Modifier,
    dockedJourney: DockedJourney? = null,
    onReopenJourney: (() -> Unit)? = null,
    onCloseJourney: (() -> Unit)? = null,
) {
    if (dockedStop == null && dockedVehicleId == null && dockedJourney == null) return

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.End,
        modifier = modifier,
    ) {
        if (dockedJourney != null && onReopenJourney != null && onCloseJourney != null) {
            JourneyChip(
                docked = dockedJourney,
                overlay = overlay,
                palette = palette,
                isDark = isDark,
                onClick = onReopenJourney,
                onClose = onCloseJourney,
            )
        }
        if (dockedVehicleId != null) {
            BusChip(
                vehicleId = dockedVehicleId,
                routeId = dockedVehicleRouteId,
                headsign = dockedVehicleHeadsign,
                overlay = overlay,
                palette = palette,
                isDark = isDark,
                onClick = onReopenBus,
                onClose = onCloseBus,
            )
        }
        if (dockedStop != null) {
            StopChip(
                stop = dockedStop,
                onClick = onReopenStop,
                onClose = onCloseStop,
            )
        }
    }
}

@Composable
fun BusChip(
    vehicleId: String,
    routeId: String?,
    headsign: String?,
    overlay: MapOverlay?,
    palette: RoutePalette,
    isDark: Boolean,
    onClick: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        tonalElevation = 6.dp,
        shadowElevation = 4.dp,
        modifier = modifier
            .clip(RoundedCornerShape(24.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        ) {
            if (!routeId.isNullOrBlank()) {
                RouteBadge(
                    routeId = routeId,
                    overlay = overlay,
                    palette = palette,
                    isDark = isDark,
                )
            } else {
                Icon(
                    imageVector = Icons.Default.DirectionsBus,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = headsign?.takeIf { it.isNotBlank() }?.prettyHeadsign() ?: stringResource(R.string.dock_bus_number, vehicleId),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            IconButton(
                onClick = onClose,
                modifier = Modifier.size(28.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.dock_close_bus),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
fun StopChip(
    stop: MapOverlayData.StopInfo,
    onClick: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        tonalElevation = 6.dp,
        shadowElevation = 4.dp,
        modifier = modifier
            .clip(RoundedCornerShape(24.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Place,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = stop.name,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            IconButton(
                onClick = onClose,
                modifier = Modifier.size(28.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.dock_close_stop),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
fun JourneyChip(
    docked: DockedJourney,
    overlay: MapOverlay?,
    palette: RoutePalette,
    isDark: Boolean,
    onClick: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstRouteId = docked.journey.rides.firstOrNull()?.routeId
    Surface(
        shape = RoundedCornerShape(24.dp),
        tonalElevation = 6.dp,
        shadowElevation = 4.dp,
        modifier = modifier
            .clip(RoundedCornerShape(24.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        ) {
            if (firstRouteId != null) {
                RouteBadge(
                    routeId = firstRouteId,
                    overlay = overlay,
                    palette = palette,
                    isDark = isDark,
                )
            } else {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.AltRoute,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = "${docked.fromLabel} \u2192 ${docked.toLabel}",
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            IconButton(
                onClick = onClose,
                modifier = Modifier.size(28.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.dock_close_journey),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}
