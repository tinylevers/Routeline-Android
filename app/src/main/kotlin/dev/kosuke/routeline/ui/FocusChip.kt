package dev.kosuke.routeline.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.RoutePattern
import dev.kosuke.routeline.core.RouteVariant
import dev.kosuke.routeline.core.Schedule
import dev.kosuke.routeline.core.ServiceStatusBuilder
import dev.kosuke.routeline.core.VehicleSample
import dev.kosuke.routeline.core.outlook
import dev.kosuke.routeline.map.FocusLabel
import dev.kosuke.routeline.map.MapFocus
import dev.kosuke.routeline.map.MapOverlay
import dev.kosuke.routeline.support.RoutePalette
import dev.kosuke.routeline.support.TimeText
import dev.kosuke.routeline.support.prettyHeadsign
import java.time.Instant

/** The colour of the ring around the first stop of the route in focus, as on the map. */
private val FirstStopRing = Color(0xFFAF52DE)

/** What the map is showing on its own, with a way to narrow it, to go back and to let go of it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FocusChip(
    focus: MapFocus,
    overlay: MapOverlay?,
    palette: RoutePalette,
    schedule: Schedule?,
    vehicles: List<VehicleSample>,
    vehicleDelays: Map<String, Double>,
    now: Instant,
    timeText: TimeText,
    onSelect: (direction: Int?, headsign: String?) -> Unit,
    onBack: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    val single = focus.routes.singleOrNull()
    val variants = single?.let { overlay?.network?.variantsOf(it) }.orEmpty()
    // A route with two directions or several destinations can be narrowed from the chip.
    val hasChoices = focus.label == null && variants.size > 1

    Surface(
        shape = RoundedCornerShape(18.dp),
        tonalElevation = 6.dp,
        shadowElevation = 4.dp,
        modifier = modifier.widthIn(max = 360.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
            if (focus.returnTo != null) {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.action_back),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Box(modifier = Modifier.weight(1f, fill = false).padding(start = 8.dp, top = 8.dp, bottom = 8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = if (hasChoices) {
                        Modifier.clickable(onClickLabel = stringResource(R.string.focus_choose)) { menu = true }
                    } else {
                        Modifier
                    },
                ) {
                    if (single != null) RouteBadge(routeId = single, overlay = overlay, palette = palette, compact = true)
                    Column(modifier = Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = focusTitle(focus, overlay),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (focus.label == null && single == null) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                for (routeId in focus.routes.take(8)) {
                                    RouteBadge(routeId = routeId, overlay = overlay, palette = palette, compact = true)
                                }
                            }
                        }
                        if (single != null && focus.label == null) {
                            // Which way, how many buses, and how many of them are late, on time and early.
                            for (variant in variants) {
                                if (focus.direction != null && focus.direction != variant.direction) continue
                                DirectionLine(single, variant, focus.headsign, schedule, vehicles, vehicleDelays, now, timeText)
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Legend(FirstStopRing, stringResource(R.string.focus_first_stop))
                                Legend(MaterialTheme.colorScheme.onSurface, stringResource(R.string.focus_last_stop))
                            }
                        }
                        if (focus.label is FocusLabel.Alert) {
                            // The dashes are the only sign of a detour on the map: say what they mean, and what is not known.
                            SmallNote(stringResource(R.string.focus_detour_dashed_note))
                        }
                    }
                    if (hasChoices) {
                        Icon(
                            Icons.Default.UnfoldMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                if (hasChoices && single != null) {
                    ChoiceMenu(
                        expanded = menu,
                        routeId = single,
                        focus = focus,
                        overlay = overlay,
                        onDismiss = { menu = false },
                        onSelect = { direction, headsign ->
                            menu = false
                            onSelect(direction, headsign)
                        },
                    )
                }
            }
            IconButton(onClick = onClear) {
                Icon(
                    Icons.Default.Close,
                    contentDescription = stringResource(R.string.action_clear_focus),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SmallNote(text: String) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun focusTitle(focus: MapFocus, overlay: MapOverlay?): String {
    when (val label = focus.label) {
        is FocusLabel.Alert -> return label.header
        is FocusLabel.Delays -> return stringResource(
            when {
                label.late && label.early -> R.string.focus_late_and_early
                label.late -> R.string.focus_late_buses
                else -> R.string.focus_early_buses
            },
        )
        null -> Unit
    }
    val single = focus.routes.singleOrNull() ?: return stringResource(R.string.focus_showing_routes)
    val direction = focus.direction ?: return stringResource(R.string.routes_both_directions)
    val pattern = focus.headsign?.let { headsign ->
        overlay?.network?.patternsOf(single, direction)?.firstOrNull { it.headsign == headsign }
    }
    if (pattern != null) return patternTitle(pattern, overlay)
    val variant = overlay?.network?.variantsOf(single)?.firstOrNull { it.direction == direction }
        ?: return stringResource(R.string.direction_fallback, direction + 1)
    return directionTitle(variant)
}

/** "D2 · Epic Campus": a destination with its route and pattern number, as the buses show them. */
private fun patternTitle(pattern: RoutePattern, overlay: MapOverlay?): String {
    val name = overlay?.routes?.get(pattern.route)?.shortName ?: pattern.route
    val place = pattern.destination.prettyHeadsign()
    return pattern.number?.let { "$name$it \u00B7 $place" } ?: place
}

@Composable
private fun directionName(variant: RouteVariant): String =
    variant.directionName.takeIf { it.isNotBlank() }?.let { localizedDirectionName(it) }
        ?: stringResource(R.string.direction_fallback, variant.direction + 1)

@Composable
private fun DirectionLine(
    routeId: String,
    variant: RouteVariant,
    headsign: String?,
    schedule: Schedule?,
    vehicles: List<VehicleSample>,
    vehicleDelays: Map<String, Double>,
    now: Instant,
    timeText: TimeText,
) {
    val counts = remember(schedule, vehicles, vehicleDelays, routeId, variant.direction, headsign) {
        schedule?.let {
            ServiceStatusBuilder.fleetCounts(it, vehicles, vehicleDelays, routeId, variant.direction, headsign)
        }
    }
    // A status too long to sit beside the direction moves under it whole, instead of squeezing into a narrow column.
    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        Icon(
            directionArrow(variant.directionName),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(12.dp),
        )
        SmallNote(directionName(variant))
        if (counts != null && counts.total > 0) {
            FleetCountsView(counts)
        } else {
            // Looked up once a minute: it reads every trip of the route.
            val outlook = remember(schedule, routeId, variant.direction, now.epochSecond / 60L) {
                schedule?.outlook(routeId = routeId, directionId = variant.direction, at = now)
            }
            SmallNote(localizedNoBuses(outlook, now, timeText))
        }
    }
}

/** What the rings on the map mean. */
@Composable
private fun Legend(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(modifier = Modifier.size(9.dp).border(2.dp, color, CircleShape))
        SmallNote(text)
    }
}

/** Both directions, then each direction with its destinations underneath (D1, D2, ...). */
@Composable
private fun ChoiceMenu(
    expanded: Boolean,
    routeId: String,
    focus: MapFocus,
    overlay: MapOverlay?,
    onDismiss: () -> Unit,
    onSelect: (Int?, String?) -> Unit,
) {
    val variants = overlay?.network?.variantsOf(routeId).orEmpty()
    val check: @Composable () -> Unit = { Icon(Icons.Default.Check, contentDescription = null) }
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.routes_both_directions)) },
            trailingIcon = if (focus.direction == null) check else null,
            onClick = { onSelect(null, null) },
        )
        for (variant in variants) {
            val all = overlay?.network?.patternsOf(routeId, variant.direction).orEmpty()
            val patterns = if (all.size > 1) all else emptyList()
            val wholeDirection = focus.direction == variant.direction && focus.headsign == null
            Text(
                text = directionName(variant),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
            DropdownMenuItem(
                text = {
                    Text(if (patterns.isEmpty()) directionTitle(variant) else stringResource(R.string.focus_all_destinations))
                },
                trailingIcon = if (wholeDirection) check else null,
                onClick = { onSelect(variant.direction, null) },
            )
            for (pattern in patterns) {
                val chosen = focus.direction == pattern.direction && focus.headsign == pattern.headsign
                DropdownMenuItem(
                    text = { Text(patternTitle(pattern, overlay)) },
                    trailingIcon = if (chosen) check else null,
                    onClick = { onSelect(pattern.direction, pattern.headsign) },
                )
            }
        }
    }
}
