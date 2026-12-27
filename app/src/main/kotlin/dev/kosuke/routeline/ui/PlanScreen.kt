package dev.kosuke.routeline.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Work
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.kosuke.routeline.support.RegionUnits
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.Coordinate
import dev.kosuke.routeline.core.Journey
import dev.kosuke.routeline.core.JourneyLeg
import dev.kosuke.routeline.core.MAX_VIA_STOPS
import dev.kosuke.routeline.core.PlanPoint
import dev.kosuke.routeline.map.MapOverlay
import dev.kosuke.routeline.plan.JourneyHighlight
import dev.kosuke.routeline.plan.MadisonPlaceGeocoder
import dev.kosuke.routeline.plan.PlaceChoice
import dev.kosuke.routeline.plan.PlanOrdering
import dev.kosuke.routeline.plan.PlanTimeMode
import dev.kosuke.routeline.plan.PlanVia
import dev.kosuke.routeline.support.JourneySort
import dev.kosuke.routeline.support.PlaceKind
import dev.kosuke.routeline.support.Preferences
import dev.kosuke.routeline.support.SavedTrip
import dev.kosuke.routeline.support.TimeText
import dev.kosuke.routeline.support.WalkSpeed
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalTime

private sealed class PickerTarget {
    data object From : PickerTarget()
    data object To : PickerTarget()
    data class Via(val viaId: String) : PickerTarget()
}

/**
 * Multi-stop trip planner screen with place search (offline stops + saved places + Madison-bounded
 * Android Geocoder), depart/arrive time picker, planner options, saved/recent trips, and journey cards.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun PlanScreen(
    from: PlaceChoice,
    to: PlaceChoice?,
    vias: List<PlanVia>,
    timeMode: PlanTimeMode,
    targetInstant: Instant,
    journeys: List<Journey>,
    hasSearched: Boolean,
    needsLocation: Boolean,
    isPlanning: Boolean,
    isSavedTrip: Boolean,
    overlay: MapOverlay?,
    preferences: Preferences,
    nearbyStopIds: List<String>,
    timeText: TimeText,
    isDark: Boolean,
    showCloseButton: Boolean,
    onSetFrom: (PlaceChoice) -> Unit,
    onSetTo: (PlaceChoice?) -> Unit,
    onSwap: () -> Unit,
    onAddVia: () -> Unit,
    onUpdateViaPlace: (String, PlaceChoice?) -> Unit,
    onUpdateViaDwell: (String, Int) -> Unit,
    onRemoveVia: (String) -> Unit,
    onSetTimeMode: (PlanTimeMode) -> Unit,
    onSetTargetInstant: (Instant) -> Unit,
    onToggleSaveTrip: () -> Unit,
    onOpenSavedTrip: (SavedTrip) -> Unit,
    onSearch: () -> Unit,
    onLoadEarlier: () -> Unit,
    onLoadLater: () -> Unit,
    onOpenJourney: (Journey, String, String) -> Unit,
    onSavePlace: (PlanPoint, PlaceKind) -> Unit,
    onRemovePlace: (String) -> Unit,
    onUpdatePreferences: ((Preferences) -> Preferences) -> Unit,
    onRequestLocationPermission: () -> Unit,
    onTurnOnLocation: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val myLocLabel = stringResource(R.string.plan_my_location)
    var pickerTarget by remember { mutableStateOf<PickerTarget?>(null) }
    var showTimePicker by remember { mutableStateOf(false) }
    var showOptionsDialog by remember { mutableStateOf(false) }

    val sortedJourneys = remember(journeys, preferences.journeySort) {
        PlanOrdering.sorted(journeys, preferences.journeySort)
    }
    val highlights = remember(sortedJourneys) {
        PlanOrdering.highlights(sortedJourneys)
    }
    val hasActiveVia = vias.any { it.place != null }
    val fromLabel = from.displayName(myLocLabel)
    val toLabel = to?.displayName(myLocLabel) ?: stringResource(R.string.plan_choose_destination)

    Column(modifier = modifier.fillMaxSize()) {
        // Header
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Text(
                text = stringResource(R.string.plan_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
            if (to != null) {
                IconButton(onClick = onToggleSaveTrip) {
                    Icon(
                        imageVector = if (isSavedTrip) Icons.Filled.Star else Icons.Outlined.StarOutline,
                        contentDescription = stringResource(
                            if (isSavedTrip) R.string.plan_unsave_trip else R.string.plan_save_trip,
                        ),
                        tint = if (isSavedTrip) Color(0xFFF59E0B) else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            IconButton(onClick = { showOptionsDialog = true }) {
                Icon(
                    imageVector = Icons.Default.Tune,
                    contentDescription = stringResource(R.string.plan_options),
                )
            }
            if (showCloseButton) {
                IconButton(onClick = onClose) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.action_close),
                    )
                }
            }
        }

        HorizontalDivider()

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            // Origin / Vias / Destination Card
            item(key = "endpoints") {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    tonalElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(12.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                EndpointField(
                                    label = stringResource(R.string.plan_from),
                                    value = fromLabel,
                                    isPlaceholder = false,
                                    onClick = { pickerTarget = PickerTarget.From },
                                )
                                EndpointField(
                                    label = stringResource(R.string.plan_to),
                                    value = toLabel,
                                    isPlaceholder = to == null,
                                    onClick = { pickerTarget = PickerTarget.To },
                                )
                            }
                            if (to != null) {
                                IconButton(onClick = onSwap) {
                                    Icon(
                                        imageVector = Icons.Default.SwapVert,
                                        contentDescription = stringResource(R.string.plan_swap),
                                    )
                                }
                            }
                        }

                        for (via in vias) {
                            ViaEditorRow(
                                via = via,
                                myLocationLabel = myLocLabel,
                                onPickPlace = { pickerTarget = PickerTarget.Via(via.id) },
                                onSelectDwell = { mins -> onUpdateViaDwell(via.id, mins) },
                                onRemove = { onRemoveVia(via.id) },
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (vias.size < MAX_VIA_STOPS) {
                                TextButton(onClick = onAddVia) {
                                    Icon(
                                        imageVector = Icons.Default.Add,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(text = stringResource(R.string.plan_add_via))
                                }
                            } else {
                                Spacer(modifier = Modifier.width(1.dp))
                            }
                            if (to != null) {
                                Button(onClick = onSearch, enabled = !isPlanning) {
                                    Text(text = stringResource(R.string.plan_search_button))
                                }
                            }
                        }
                    }
                }
            }

            // Time mode selector
            item(key = "time-mode") {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FilterChip(
                        selected = timeMode == PlanTimeMode.LEAVE_NOW,
                        onClick = { onSetTimeMode(PlanTimeMode.LEAVE_NOW) },
                        label = { Text(stringResource(R.string.plan_leave_now)) },
                    )
                    FilterChip(
                        selected = timeMode == PlanTimeMode.DEPART_AT,
                        onClick = {
                            onSetTimeMode(PlanTimeMode.DEPART_AT)
                            showTimePicker = true
                        },
                        label = {
                            val t = if (timeMode == PlanTimeMode.DEPART_AT) {
                                " \u00B7 ${timeText.clock(targetInstant)}"
                            } else {
                                ""
                            }
                            Text(stringResource(R.string.plan_depart_at) + t)
                        },
                    )
                    FilterChip(
                        selected = timeMode == PlanTimeMode.ARRIVE_BY,
                        onClick = {
                            onSetTimeMode(PlanTimeMode.ARRIVE_BY)
                            showTimePicker = true
                        },
                        label = {
                            val t = if (timeMode == PlanTimeMode.ARRIVE_BY) {
                                " \u00B7 ${timeText.clock(targetInstant)}"
                            } else {
                                ""
                            }
                            Text(stringResource(R.string.plan_arrive_by) + t)
                        },
                    )
                    if (timeMode != PlanTimeMode.LEAVE_NOW) {
                        OutlinedButton(
                            onClick = { showTimePicker = true },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Schedule,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(timeText.clock(targetInstant))
                        }
                    }
                }
            }

            if (isPlanning) {
                item(key = "planning-spinner") {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp),
                    ) {
                        CircularProgressIndicator()
                    }
                }
            }

            if (needsLocation && to != null && !isPlanning) {
                item(key = "plan-needs-location") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = stringResource(R.string.plan_location_unavailable),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            TextButton(onClick = onTurnOnLocation) {
                                Text(stringResource(R.string.plan_turn_on_location))
                            }
                        }
                    }
                }
            }

            // Results
            if (hasSearched && to != null && !isPlanning) {
                if (sortedJourneys.isEmpty()) {
                    item(key = "plan-empty") {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = stringResource(R.string.plan_no_results),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(14.dp),
                            )
                        }
                    }
                } else {
                    item(key = "sort-chips") {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val sorts = listOf(
                                JourneySort.ARRIVAL to R.string.plan_sort_arrival,
                                JourneySort.DEPARTURE to R.string.plan_sort_departure,
                                JourneySort.FEWEST_TRANSFERS to R.string.plan_sort_transfers,
                                JourneySort.LEAST_WALKING to R.string.plan_sort_walk,
                            )
                            items(sorts) { (sort, labelRes) ->
                                FilterChip(
                                    selected = preferences.journeySort == sort,
                                    onClick = {
                                        onUpdatePreferences { it.copy(journeySort = sort) }
                                    },
                                    label = { Text(stringResource(labelRes)) },
                                )
                            }
                        }
                    }

                    if (!hasActiveVia) {
                        item(key = "earlier-btn") {
                            OutlinedButton(
                                onClick = onLoadEarlier,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(R.string.plan_earlier))
                            }
                        }
                    }

                    items(sortedJourneys, key = { it.id }) { journey ->
                        JourneyResultCard(
                            journey = journey,
                            highlights = highlights[journey.id].orEmpty(),
                            overlay = overlay,
                            preferences = preferences,
                            timeText = timeText,
                            isDark = isDark,
                            onClick = { onOpenJourney(journey, fromLabel, toLabel) },
                        )
                    }

                    if (!hasActiveVia) {
                        item(key = "later-btn") {
                            OutlinedButton(
                                onClick = onLoadLater,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(R.string.plan_later))
                            }
                        }
                    }
                }
            }

            // Saved trips & recent trips shortcuts
            if (preferences.savedTrips.isNotEmpty()) {
                item(key = "saved-trips-hdr") {
                    Text(
                        text = stringResource(R.string.plan_saved_trips),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.semantics { heading() },
                    )
                }
                items(preferences.savedTrips, key = { "saved-${it.id}" }) { saved ->
                    SavedTripRow(
                        saved = saved,
                        myLocationLabel = myLocLabel,
                        icon = Icons.Default.Bookmark,
                        onClick = { onOpenSavedTrip(saved) },
                    )
                }
            }

            if (preferences.recentTrips.isNotEmpty() && !hasSearched) {
                item(key = "recent-trips-hdr") {
                    Text(
                        text = stringResource(R.string.plan_recent_trips),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.semantics { heading() },
                    )
                }
                items(preferences.recentTrips.take(10), key = { "recent-${it.id}" }) { recent ->
                    SavedTripRow(
                        saved = recent,
                        myLocationLabel = myLocLabel,
                        icon = Icons.Default.History,
                        onClick = { onOpenSavedTrip(recent) },
                    )
                }
            }
        }
    }

    // Place Picker Dialog
    val activeTarget = pickerTarget
    if (activeTarget != null) {
        PlacePickerDialog(
            overlay = overlay,
            preferences = preferences,
            nearbyStopIds = nearbyStopIds,
            isDark = isDark,
            onRequestLocationPermission = onRequestLocationPermission,
            onSavePlace = onSavePlace,
            onRemovePlace = onRemovePlace,
            onPick = { chosen ->
                when (activeTarget) {
                    PickerTarget.From -> onSetFrom(chosen)
                    PickerTarget.To -> onSetTo(chosen)
                    is PickerTarget.Via -> onUpdateViaPlace(activeTarget.viaId, chosen)
                }
                pickerTarget = null
            },
            onDismiss = { pickerTarget = null },
        )
    }

    // Time Picker Dialog
    if (showTimePicker) {
        val zoned = targetInstant.atZone(timeText.zoneId)
        val pickerState = rememberTimePickerState(
            initialHour = zoned.hour,
            initialMinute = zoned.minute,
            is24Hour = timeText.use24Hour,
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text(stringResource(R.string.plan_pick_time)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    TimePicker(state = pickerState)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val nextZoned = zoned.with(LocalTime.of(pickerState.hour, pickerState.minute))
                        onSetTargetInstant(nextZoned.toInstant())
                        showTimePicker = false
                    },
                ) {
                    Text(stringResource(R.string.action_done))
                }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    // Planner Options Dialog
    if (showOptionsDialog) {
        PlannerOptionsDialog(
            preferences = preferences,
            onUpdatePreferences = onUpdatePreferences,
            onDismiss = { showOptionsDialog = false },
        )
    }
}

@Composable
private fun EndpointField(
    label: String,
    value: String,
    isPlaceholder: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {},
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.width(46.dp),
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isPlaceholder) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ViaEditorRow(
    via: PlanVia,
    myLocationLabel: String,
    onPickPlace: () -> Unit,
    onSelectDwell: (Int) -> Unit,
    onRemove: () -> Unit,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f))
            .padding(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = via.place?.displayName(myLocationLabel)
                    ?: stringResource(R.string.plan_via_placeholder),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = if (via.place == null) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onPickPlace)
                    .padding(horizontal = 6.dp, vertical = 6.dp),
            )
            IconButton(onClick = onRemove) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.action_remove),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(PlanVia.DWELL_CHOICES) { mins ->
                FilterChip(
                    selected = via.dwellMinutes == mins,
                    onClick = { onSelectDwell(mins) },
                    label = { Text(stringResource(R.string.plan_dwell_minutes, mins)) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun JourneyResultCard(
    journey: Journey,
    highlights: List<JourneyHighlight>,
    overlay: MapOverlay?,
    preferences: Preferences,
    timeText: TimeText,
    isDark: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {},
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = timeText.clockRange(journey.departure, journey.arrival),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                if (journey.usesLiveData) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF16A34A)),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Text(
                    text = localizedDuration(journey.durationSeconds),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            if (highlights.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    for (hl in highlights) {
                        val label = when (hl) {
                            JourneyHighlight.FASTEST -> stringResource(R.string.plan_hl_fastest)
                            JourneyHighlight.FEWEST_TRANSFERS -> stringResource(R.string.plan_hl_transfers)
                            JourneyHighlight.LEAST_WALKING -> stringResource(R.string.plan_hl_walk)
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (leg in journey.legs) {
                    when (leg) {
                        is JourneyLeg.Walk -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.DirectionsWalk,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = TimeText.distance(leg.leg.meters, RegionUnits.imperial),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        is JourneyLeg.Ride -> {
                            RouteBadge(
                                routeId = leg.leg.routeId,
                                overlay = overlay,
                                palette = preferences.routePalette,
                            )
                        }
                    }
                }
            }

            val transferText = if (journey.transfers == 0) {
                stringResource(R.string.plan_transfers_none)
            } else {
                pluralStringResource(R.plurals.plan_transfers_count, journey.transfers, journey.transfers)
            }
            Text(
                text = "$transferText \u00B7 ${stringResource(R.string.plan_walk_summary, TimeText.distance(journey.walkingMeters, RegionUnits.imperial))}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SavedTripRow(
    saved: SavedTrip,
    myLocationLabel: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    val fromName = saved.from.toChoice().displayName(myLocationLabel)
    val toName = saved.to.toChoice().displayName(myLocationLabel)
    Surface(
        shape = RoundedCornerShape(12.dp),
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {},
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(12.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = "$fromName \u2192 $toName",
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PlacePickerDialog(
    overlay: MapOverlay?,
    preferences: Preferences,
    nearbyStopIds: List<String>,
    isDark: Boolean,
    onRequestLocationPermission: () -> Unit,
    onSavePlace: (PlanPoint, PlaceKind) -> Unit,
    onRemovePlace: (String) -> Unit,
    onPick: (PlaceChoice) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val geocoder = remember(context) { MadisonPlaceGeocoder(context) }
    var query by remember { mutableStateOf("") }
    var geoResults by remember { mutableStateOf<List<PlanPoint>>(emptyList()) }
    var isGeocoding by remember { mutableStateOf(false) }

    val trimmed = query.trim()
    LaunchedEffect(trimmed) {
        if (trimmed.length < 3) {
            geoResults = emptyList()
            isGeocoding = false
            return@LaunchedEffect
        }
        delay(350L)
        isGeocoding = true
        geoResults = geocoder.search(trimmed)
        isGeocoding = false
    }

    val matchingStops = remember(trimmed, overlay, nearbyStopIds) {
        if (trimmed.isEmpty() || overlay == null) {
            nearbyStopIds.mapNotNull { overlay?.stops?.get(it) }
        } else {
            overlay.data.stops.filter {
                it.name.contains(trimmed, ignoreCase = true) ||
                    it.code.contains(trimmed, ignoreCase = true)
            }.take(40)
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            tonalElevation = 8.dp,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 580.dp),
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.plan_picker_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_close))
                    }
                }

                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = if (query.isNotEmpty()) {
                        {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Default.Clear, contentDescription = stringResource(R.string.action_close))
                            }
                        }
                    } else {
                        null
                    },
                    placeholder = { Text(stringResource(R.string.plan_picker_search_hint)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                )

                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (trimmed.isEmpty()) {
                        item(key = "my-loc") {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        onRequestLocationPermission()
                                        onPick(PlaceChoice.MyLocation)
                                    }
                                    .padding(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MyLocation,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = stringResource(R.string.plan_my_location),
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }

                        if (preferences.savedPlaces.isNotEmpty()) {
                            item(key = "saved-hdr") {
                                Text(
                                    text = stringResource(R.string.plan_picker_saved_places),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
                                )
                            }
                            items(preferences.savedPlaces, key = { "sp-${it.id}" }) { sp ->
                                val icon = when (sp.kind) {
                                    PlaceKind.HOME -> Icons.Default.Home
                                    PlaceKind.WORK -> Icons.Default.Work
                                    PlaceKind.OTHER -> Icons.Default.Place
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { onPick(PlaceChoice.Point(sp.toPlanPoint())) }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                ) {
                                    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(sp.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                        if (sp.kind != PlaceKind.OTHER) {
                                            Text(
                                                text = stringResource(
                                                    if (sp.kind == PlaceKind.HOME) R.string.plan_picker_home else R.string.plan_picker_work,
                                                ),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    IconButton(onClick = { onRemovePlace(sp.id) }) {
                                        Icon(
                                            imageVector = Icons.Default.Delete,
                                            contentDescription = stringResource(R.string.action_remove),
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (isGeocoding) {
                        item(key = "geocoding-loading") {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(8.dp),
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.plan_picker_geocoder_places),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        }
                    }

                    if (geoResults.isNotEmpty()) {
                        item(key = "geo-hdr") {
                            Text(
                                text = stringResource(R.string.plan_picker_geocoder_places),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
                            )
                        }
                        items(geoResults.size, key = { "geo-$it-${geoResults[it].name}" }) { idx ->
                            val pt = geoResults[idx]
                            PickablePointRow(
                                point = pt,
                                subtitle = null,
                                onPick = { onPick(PlaceChoice.Point(pt)) },
                                onSaveAs = { kind -> onSavePlace(pt, kind) },
                            )
                        }
                    }

                    if (matchingStops.isNotEmpty()) {
                        item(key = "stops-hdr") {
                            Text(
                                text = stringResource(R.string.plan_picker_stops),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
                            )
                        }
                        items(matchingStops, key = { "stop-${it.id}" }) { stop ->
                            val pt = PlanPoint(
                                name = stop.name,
                                coordinate = Coordinate(stop.latitude, stop.longitude),
                                stopId = stop.id,
                            )
                            val sub = stop.code.takeIf { it.isNotEmpty() }?.let {
                                stringResource(R.string.stop_code_format, it)
                            }
                            PickablePointRow(
                                point = pt,
                                subtitle = sub,
                                onPick = { onPick(PlaceChoice.Point(pt)) },
                                onSaveAs = { kind -> onSavePlace(pt, kind) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PickablePointRow(
    point: PlanPoint,
    subtitle: String?,
    onPick: () -> Unit,
    onSaveAs: (PlaceKind) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onPick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
    ) {
        Icon(
            imageVector = Icons.Default.LocationOn,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = point.name,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        var saveMenuExpanded by remember { mutableStateOf(false) }
        Box {
            IconButton(onClick = { saveMenuExpanded = true }) {
                Icon(
                    imageVector = Icons.Default.BookmarkAdd,
                    contentDescription = stringResource(R.string.plan_picker_save_place),
                    modifier = Modifier.size(18.dp),
                )
            }
            DropdownMenu(
                expanded = saveMenuExpanded,
                onDismissRequest = { saveMenuExpanded = false },
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.plan_picker_save_home)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Home,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    onClick = {
                        saveMenuExpanded = false
                        onSaveAs(PlaceKind.HOME)
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.plan_picker_save_work)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Work,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    onClick = {
                        saveMenuExpanded = false
                        onSaveAs(PlaceKind.WORK)
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.plan_picker_save_place)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.BookmarkAdd,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    onClick = {
                        saveMenuExpanded = false
                        onSaveAs(PlaceKind.OTHER)
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlannerOptionsDialog(
    preferences: Preferences,
    onUpdatePreferences: ((Preferences) -> Preferences) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.plan_options)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.settings_walk_speed), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (speed in WalkSpeed.entries) {
                        val labelRes = when (speed) {
                            WalkSpeed.SLOW -> R.string.settings_walk_slow
                            WalkSpeed.NORMAL -> R.string.settings_walk_normal
                            WalkSpeed.FAST -> R.string.settings_walk_fast
                        }
                        FilterChip(
                            selected = preferences.walkSpeed == speed,
                            onClick = { onUpdatePreferences { it.copy(walkSpeed = speed) } },
                            label = { Text(stringResource(labelRes)) },
                        )
                    }
                }

                Text(stringResource(R.string.settings_max_walk), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (meters in listOf(400, 800, 1_200, 2_000)) {
                        FilterChip(
                            selected = preferences.maxWalkMeters == meters,
                            onClick = { onUpdatePreferences { it.copy(maxWalkMeters = meters) } },
                            label = { Text(TimeText.distance(meters.toDouble(), RegionUnits.imperial)) },
                        )
                    }
                }

                Text(stringResource(R.string.settings_max_transfers), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (transfers in 0..3) {
                        FilterChip(
                            selected = preferences.maxTransfers == transfers,
                            onClick = { onUpdatePreferences { it.copy(maxTransfers = transfers) } },
                            label = { Text(transfers.toString()) },
                        )
                    }
                }

                Text(stringResource(R.string.settings_transfer_buffer), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (secs in listOf(60, 180, 300)) {
                        FilterChip(
                            selected = preferences.transferSeconds == secs,
                            onClick = { onUpdatePreferences { it.copy(transferSeconds = secs) } },
                            label = { Text(stringResource(R.string.duration_minutes_short, secs / 60)) },
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.settings_accessible_only),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = preferences.accessibleOnly,
                        onCheckedChange = { checked ->
                            onUpdatePreferences { it.copy(accessibleOnly = checked) }
                        },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_done))
            }
        },
    )
}
