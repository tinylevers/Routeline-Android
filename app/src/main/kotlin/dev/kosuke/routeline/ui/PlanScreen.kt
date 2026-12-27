package dev.kosuke.routeline.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.RemoveCircle
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.Journey
import dev.kosuke.routeline.core.JourneyLeg
import dev.kosuke.routeline.core.MAX_VIA_STOPS
import dev.kosuke.routeline.core.PlanPoint
import dev.kosuke.routeline.map.MapOverlay
import dev.kosuke.routeline.plan.JourneyHighlight
import dev.kosuke.routeline.plan.PlaceChoice
import dev.kosuke.routeline.plan.PlanOrdering
import dev.kosuke.routeline.plan.PlanTimeMode
import dev.kosuke.routeline.plan.PlanVia
import dev.kosuke.routeline.support.JourneySort
import dev.kosuke.routeline.support.PlaceKind
import dev.kosuke.routeline.support.Preferences
import dev.kosuke.routeline.support.RegionUnits
import dev.kosuke.routeline.support.SavedTrip
import dev.kosuke.routeline.support.StoredPlace
import dev.kosuke.routeline.support.TimeText
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.ceil

private const val TIGHT_TRANSFER_SECONDS = 180.0
private const val RECENT_TRIPS_SHOWN = 8
private const val DAY_MILLIS = 86_400_000L

private val SavedStar = Color(0xFFF59E0B)
private val StopoverPurple = Color(0xFF9333EA)

private sealed class PickerTarget {
    data object From : PickerTarget()
    data object To : PickerTarget()
    data object Home : PickerTarget()
    data object Work : PickerTarget()
    data object AddPlace : PickerTarget()
    data class Via(val viaId: String) : PickerTarget()
}

/** What the planner shows. */
data class PlanState(
    val from: PlaceChoice,
    val to: PlaceChoice?,
    val vias: List<PlanVia>,
    val timeMode: PlanTimeMode,
    val targetInstant: Instant,
    val journeys: List<Journey>,
    val hasSearched: Boolean,
    val needsLocation: Boolean,
    val isPlanning: Boolean,
    val isLoadingMore: Boolean,
    val noEarlier: Boolean,
    val noLater: Boolean,
    val timetableReady: Boolean,
    val isSavedTrip: Boolean,
) {
    val canSearch: Boolean get() = to != null && vias.all { it.place != null }
}

/** What the rider can do in the planner. */
data class PlanActions(
    val setFrom: (PlaceChoice) -> Unit,
    val setTo: (PlaceChoice) -> Unit,
    val swap: () -> Unit,
    val addVia: () -> Unit,
    val setViaPlace: (String, PlaceChoice) -> Unit,
    val setViaDwell: (String, Int) -> Unit,
    val removeVia: (String) -> Unit,
    val setTimeMode: (PlanTimeMode) -> Unit,
    val setTargetInstant: (Instant) -> Unit,
    val toggleSaved: () -> Unit,
    val openTrip: (SavedTrip) -> Unit,
    val search: () -> Unit,
    val loadEarlier: () -> Unit,
    val loadLater: () -> Unit,
    val openJourney: (Journey, String, String) -> Unit,
    val savePlace: (PlanPoint, PlaceKind) -> Unit,
    val removePlace: (String) -> Unit,
    val directionsTo: (PlanPoint) -> Unit,
    val directionsFrom: (PlanPoint) -> Unit,
    val editPlaces: () -> Unit,
    val removeTrip: (String) -> Unit,
    val moveTrip: (Int, Int) -> Unit,
    val updatePreferences: ((Preferences) -> Preferences) -> Unit,
    val requestLocationPermission: () -> Unit,
    val turnOnLocation: () -> Unit,
    val close: () -> Unit,
)

/** Where do you want to go? Pick two places and get journeys that take live delays into account. */
@Composable
fun PlanScreen(
    state: PlanState,
    actions: PlanActions,
    overlay: MapOverlay?,
    preferences: Preferences,
    timeText: TimeText,
    now: Instant,
    isOnline: Boolean,
    locationDenied: Boolean,
    showCloseButton: Boolean,
    modifier: Modifier = Modifier,
) {
    val myLocation = stringResource(R.string.plan_my_location)
    var picking by remember { mutableStateOf<PickerTarget?>(null) }
    var showOptions by remember { mutableStateOf(false) }
    var showAllRecents by rememberSaveable { mutableStateOf(false) }

    val sorted = remember(state.journeys, preferences.journeySort) {
        PlanOrdering.sorted(state.journeys, preferences.journeySort)
    }
    val highlights = remember(state.journeys) { PlanOrdering.highlights(state.journeys) }
    val fromLabel = state.from.displayName(myLocation)
    val toLabel = state.to?.displayName(myLocation).orEmpty()
    // Recent trips that are not already kept with the star.
    val recents = preferences.recentTrips.filterNot { recent ->
        preferences.savedTrips.any { it.matches(recent.from, recent.to, recent.vias) }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Text(
                text = stringResource(R.string.plan_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            IconButton(onClick = { showOptions = true }) {
                Icon(Icons.Default.Tune, contentDescription = stringResource(R.string.plan_options))
            }
            if (showCloseButton) {
                IconButton(onClick = actions.close) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_close))
                }
            }
        }
        HorizontalDivider()

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "places") {
                SavedPlaceChips(preferences, actions, onPick = { picking = it })
            }
            if (preferences.savedTrips.isNotEmpty()) {
                item(key = "saved-trips") {
                    SettingsSection(stringResource(R.string.plan_saved_trips)) {
                        val trips = preferences.savedTrips
                        trips.forEachIndexed { index, trip ->
                            TripRow(
                                title = trip.title(myLocation),
                                icon = Icons.Default.Star,
                                tint = SavedStar,
                                onClick = { actions.openTrip(trip) },
                                menu = buildList {
                                    if (index > 0) add(R.string.action_move_up to { actions.moveTrip(index, index - 1) })
                                    if (index < trips.lastIndex) {
                                        add(R.string.action_move_down to { actions.moveTrip(index, index + 1) })
                                    }
                                    add(R.string.action_remove to { actions.removeTrip(trip.id) })
                                },
                            )
                        }
                    }
                }
            }
            item(key = "inputs") {
                Inputs(state, actions, preferences, timeText, onPick = { picking = it })
            }

            when {
                state.isPlanning -> item(key = "searching") {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text(
                            stringResource(R.string.plan_finding),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                state.needsLocation -> item(key = "needs-location") {
                    Column {
                        Warning(stringResource(R.string.plan_location_unavailable))
                        TextButton(onClick = actions.turnOnLocation) {
                            Text(stringResource(R.string.plan_turn_on_location))
                        }
                    }
                }
                !state.timetableReady && state.canSearch -> item(key = "no-timetable") {
                    Warning(stringResource(R.string.plan_timetable_not_loaded))
                }
                state.hasSearched -> {
                    if (sorted.isEmpty()) {
                        item(key = "none") {
                            Column {
                                Text(
                                    stringResource(R.string.plan_no_results),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (preferences.accessibleOnly || preferences.maxTransfers < 3) {
                                    TextButton(onClick = { showOptions = true }) {
                                        Text(stringResource(R.string.plan_review_options))
                                    }
                                }
                            }
                        }
                    } else {
                        item(key = "routes-header") { RoutesHeader(preferences, actions) }
                        if (!state.noEarlier) {
                            item(key = "earlier") {
                                MoreButton(
                                    stringResource(R.string.plan_earlier),
                                    Icons.Default.ArrowUpward,
                                    state.isLoadingMore,
                                    actions.loadEarlier,
                                )
                            }
                        }
                        items(sorted, key = { it.id }) { journey ->
                            JourneyCard(
                                journey = journey,
                                highlights = highlights[journey.id].orEmpty(),
                                overlay = overlay,
                                preferences = preferences,
                                timeText = timeText,
                                now = now,
                                onClick = { actions.openJourney(journey, fromLabel, toLabel) },
                            )
                        }
                        if (!state.noLater) {
                            item(key = "later") {
                                MoreButton(
                                    stringResource(R.string.plan_later),
                                    Icons.Default.ArrowDownward,
                                    state.isLoadingMore,
                                    actions.loadLater,
                                )
                            }
                        }
                    }
                }
                else -> {
                    if (preferences.savedTrips.isEmpty() && recents.isEmpty()) {
                        item(key = "idle") { SheetNote(stringResource(R.string.plan_idle)) }
                    }
                    if (recents.isNotEmpty()) {
                        item(key = "recents") {
                            SettingsSection(stringResource(R.string.plan_recent_trips)) {
                                for (trip in if (showAllRecents) recents else recents.take(RECENT_TRIPS_SHOWN)) {
                                    TripRow(
                                        title = trip.title(myLocation),
                                        icon = Icons.Default.History,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        onClick = { actions.openTrip(trip) },
                                    )
                                }
                                if (recents.size > RECENT_TRIPS_SHOWN) {
                                    TextButton(onClick = { showAllRecents = !showAllRecents }) {
                                        Text(
                                            if (showAllRecents) {
                                                stringResource(R.string.plan_show_fewer)
                                            } else {
                                                stringResource(R.string.plan_show_all, recents.size)
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    picking?.let { target ->
        PlacePickerDialog(
            title = stringResource(
                when (target) {
                    PickerTarget.From -> R.string.plan_pick_start
                    PickerTarget.To -> R.string.plan_pick_destination
                    PickerTarget.Home -> R.string.plan_picker_home
                    PickerTarget.Work -> R.string.plan_picker_work
                    PickerTarget.AddPlace -> R.string.plan_pick_save
                    is PickerTarget.Via -> R.string.plan_via_placeholder
                },
            ),
            allowsMyLocation = target == PickerTarget.From || target == PickerTarget.To,
            overlay = overlay,
            preferences = preferences,
            isOnline = isOnline,
            locationDenied = locationDenied,
            onRequestLocationPermission = actions.requestLocationPermission,
            onSavePlace = actions.savePlace,
            onPick = { choice ->
                picking = null
                val point = (choice as? PlaceChoice.Point)?.point
                when (target) {
                    PickerTarget.From -> actions.setFrom(choice)
                    PickerTarget.To -> actions.setTo(choice)
                    is PickerTarget.Via -> actions.setViaPlace(target.viaId, choice)
                    PickerTarget.Home -> point?.let { actions.savePlace(it, PlaceKind.HOME) }
                    PickerTarget.Work -> point?.let { actions.savePlace(it, PlaceKind.WORK) }
                    PickerTarget.AddPlace -> point?.let { actions.savePlace(it, PlaceKind.OTHER) }
                }
            },
            onDismiss = { picking = null },
        )
    }

    if (showOptions) {
        // Closing the options plans again when results are showing.
        val close = {
            showOptions = false
            if (state.hasSearched) actions.search()
        }
        AlertDialog(
            onDismissRequest = close,
            title = { Text(stringResource(R.string.plan_options)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    PlanOptionsForm(preferences, actions.updatePreferences)
                }
            },
            confirmButton = { TextButton(onClick = close) { Text(stringResource(R.string.action_done)) } },
        )
    }
}

@Composable
private fun Warning(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Default.Warning, contentDescription = null, tint = StatusColors.late, modifier = Modifier.size(20.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = StatusColors.late)
    }
}

/** Home, work and the other saved places, one tap from directions to them. */
@Composable
private fun SavedPlaceChips(preferences: Preferences, actions: PlanActions, onPick: (PickerTarget) -> Unit) {
    val places = preferences.savedPlaces
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.settings_saved_places),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            TextButton(onClick = actions.editPlaces) { Text(stringResource(R.string.plan_edit)) }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        ) {
            for ((kind, target) in listOf(PlaceKind.HOME to PickerTarget.Home, PlaceKind.WORK to PickerTarget.Work)) {
                val place = places.firstOrNull { it.kind == kind }
                if (place != null) {
                    SavedPlaceChip(place, actions, onChange = { onPick(target) })
                } else {
                    Chip(
                        icon = kind.icon(),
                        text = stringResource(
                            if (kind == PlaceKind.HOME) R.string.plan_set_home else R.string.plan_set_work,
                        ),
                        filled = false,
                        onClick = { onPick(target) },
                    )
                }
            }
            for (place in places.filter { it.kind == PlaceKind.OTHER }) {
                SavedPlaceChip(place, actions, onChange = null)
            }
            Chip(
                icon = Icons.Default.Add,
                text = stringResource(R.string.plan_add_place),
                filled = false,
                onClick = { onPick(PickerTarget.AddPlace) },
            )
        }
    }
}

/** A saved place: a tap plans the way there; a long press offers the rest. */
@Composable
private fun SavedPlaceChip(place: StoredPlace, actions: PlanActions, onChange: (() -> Unit)?) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Chip(
            icon = place.kind.icon(),
            text = place.name,
            filled = true,
            onClick = { actions.directionsTo(place.toPlanPoint()) },
            onLongClick = { menu = true },
        )
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            val entries = buildList {
                add(R.string.plan_directions_from to { actions.directionsFrom(place.toPlanPoint()) })
                if (onChange != null) add(R.string.plan_change to onChange)
                add(R.string.plan_edit to actions.editPlaces)
                add(R.string.action_remove to { actions.removePlace(place.id) })
            }
            for ((label, action) in entries) {
                DropdownMenuItem(
                    text = { Text(stringResource(label)) },
                    onClick = {
                        menu = false
                        action()
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Chip(icon: ImageVector, text: String, filled: Boolean, onClick: () -> Unit, onLongClick: (() -> Unit)? = null) {
    val outline = MaterialTheme.colorScheme.outline
    val color = if (filled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .clip(CircleShape)
            .then(
                if (filled) {
                    Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f))
                } else {
                    // A dashed outline marks a place that is still to be chosen.
                    Modifier.drawBehind {
                        drawRoundRect(
                            color = outline,
                            cornerRadius = CornerRadius(size.height / 2),
                            style = Stroke(
                                width = 1.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())),
                            ),
                        )
                    }
                },
            )
            .combinedClickable(role = Role.Button, onClick = onClick, onLongClick = onLongClick)
            .heightIn(min = 40.dp)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
        Text(text, style = MaterialTheme.typography.labelLarge, color = color)
    }
}

@Composable
private fun TripRow(
    title: String,
    icon: ImageVector,
    tint: Color,
    onClick: () -> Unit,
    menu: List<Pair<Int, () -> Unit>> = emptyList(),
) {
    var open by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(vertical = 4.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(
            title,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (menu.isNotEmpty()) {
            Box {
                IconButton(onClick = { open = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.action_more_for, title))
                }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    for ((label, action) in menu) {
                        DropdownMenuItem(
                            text = { Text(stringResource(label)) },
                            onClick = {
                                open = false
                                action()
                            },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Inputs(
    state: PlanState,
    actions: PlanActions,
    preferences: Preferences,
    timeText: TimeText,
    onPick: (PickerTarget) -> Unit,
) {
    val myLocation = stringResource(R.string.plan_my_location)
    SettingsSection(null) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    PlaceButton(
                        marker = { Box(Modifier.size(10.dp).background(Color(0xFF2563EB), CircleShape)) },
                        title = stringResource(R.string.plan_from),
                        choice = state.from,
                        myLocation = myLocation,
                        onSave = actions.savePlace,
                        onClick = { onPick(PickerTarget.From) },
                    )
                    for (via in state.vias) {
                        HorizontalDivider(modifier = Modifier.padding(start = 28.dp))
                        ViaRow(via, actions, myLocation, onClick = { onPick(PickerTarget.Via(via.id)) })
                    }
                    HorizontalDivider(modifier = Modifier.padding(start = 28.dp))
                    PlaceButton(
                        marker = {
                            Icon(Icons.Default.Place, contentDescription = null, tint = Color(0xFFDC2626), modifier = Modifier.size(18.dp))
                        },
                        title = stringResource(R.string.plan_to),
                        choice = state.to,
                        myLocation = myLocation,
                        onSave = actions.savePlace,
                        onClick = { onPick(PickerTarget.To) },
                    )
                }
                IconButton(onClick = actions.swap) {
                    Icon(Icons.Default.SwapVert, contentDescription = stringResource(R.string.plan_swap))
                }
            }
            if (state.vias.size < MAX_VIA_STOPS) {
                TextButton(onClick = actions.addVia) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.plan_add_via))
                }
            }

            val modes = listOf(
                PlanTimeMode.LEAVE_NOW to R.string.plan_leave_now,
                PlanTimeMode.DEPART_AT to R.string.plan_depart_at,
                PlanTimeMode.ARRIVE_BY to R.string.plan_arrive_by,
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                modes.forEachIndexed { index, (mode, label) ->
                    SegmentedButton(
                        selected = state.timeMode == mode,
                        onClick = { actions.setTimeMode(mode) },
                        shape = SegmentedButtonDefaults.itemShape(index, modes.size),
                        icon = {},
                    ) {
                        Text(stringResource(label), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            if (state.timeMode != PlanTimeMode.LEAVE_NOW) {
                DateAndTime(state.targetInstant, timeText, actions.setTargetInstant)
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = actions.search,
                    enabled = state.canSearch && !state.isPlanning,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.plan_search_button), fontWeight = FontWeight.SemiBold)
                }
                if (state.canSearch) {
                    OutlinedButton(onClick = actions.toggleSaved, contentPadding = PaddingValues(horizontal = 12.dp)) {
                        Icon(
                            imageVector = if (state.isSavedTrip) Icons.Filled.Star else Icons.Outlined.StarOutline,
                            contentDescription = stringResource(
                                if (state.isSavedTrip) R.string.plan_unsave_trip else R.string.plan_save_trip,
                            ),
                            tint = if (state.isSavedTrip) SavedStar else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlaceButton(
    marker: @Composable () -> Unit,
    title: String,
    choice: PlaceChoice?,
    myLocation: String,
    onSave: (PlanPoint, PlaceKind) -> Unit,
    onClick: () -> Unit,
) {
    val button: @Composable ((() -> Unit)?) -> Unit = { openMenu ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = openMenu,
                    onLongClickLabel = if (openMenu != null) stringResource(R.string.plan_picker_save_place) else null,
                )
                .heightIn(min = 48.dp)
                .padding(vertical = 6.dp),
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.width(18.dp)) { marker() }
            Spacer(Modifier.width(10.dp))
            Column {
                Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    text = choice?.displayName(myLocation) ?: stringResource(R.string.plan_choose_destination),
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (choice == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
    val point = (choice as? PlaceChoice.Point)?.point
    if (point != null) {
        SaveablePlace(point, onSave) { openMenu -> button(openMenu) }
    } else {
        button(null)
    }
}

/** A stop on the way: where, how long to stay, and a button to take it out. */
@Composable
private fun ViaRow(via: PlanVia, actions: PlanActions, myLocation: String, onClick: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.width(18.dp)) {
            Icon(
                Icons.Outlined.Circle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(10.dp),
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Column(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp)) {
                Text(
                    stringResource(R.string.plan_via_title),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = via.place?.displayName(myLocation) ?: stringResource(R.string.plan_choose_destination),
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (via.place == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
            }
            Box {
                TextButton(onClick = { menu = true }, contentPadding = PaddingValues(0.dp)) {
                    Text(
                        stringResource(R.string.plan_stay_for, stringResource(R.string.plan_dwell_minutes, via.dwellMinutes)),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    for (minutes in PlanVia.DWELL_CHOICES) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.plan_dwell_minutes, minutes)) },
                            trailingIcon = if (minutes == via.dwellMinutes) {
                                { Icon(Icons.Default.Check, contentDescription = stringResource(R.string.a11y_selected)) }
                            } else {
                                null
                            },
                            onClick = {
                                menu = false
                                actions.setViaDwell(via.id, minutes)
                            },
                        )
                    }
                }
            }
        }
        IconButton(onClick = { actions.removeVia(via.id) }) {
            Icon(
                Icons.Default.RemoveCircle,
                contentDescription = stringResource(R.string.plan_remove_via),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** The day and time to leave at or to arrive by. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateAndTime(instant: Instant, timeText: TimeText, onChange: (Instant) -> Unit) {
    var pickingDate by remember { mutableStateOf(false) }
    var pickingTime by remember { mutableStateOf(false) }
    val local = instant.atZone(timeText.zoneId)
    val dateText = local.toLocalDate().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.plan_time_label), modifier = Modifier.weight(1f))
        OutlinedButton(onClick = { pickingDate = true }) { Text(dateText) }
        OutlinedButton(onClick = { pickingTime = true }) { Text(timeText.clock(instant)) }
    }

    if (pickingDate) {
        // The date picker counts days as midnights in UTC.
        val today = LocalDate.now(timeText.zoneId).toEpochDay() * DAY_MILLIS
        val state = rememberDatePickerState(
            initialSelectedDateMillis = local.toLocalDate().toEpochDay() * DAY_MILLIS,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis >= today
            },
        )
        DatePickerDialog(
            onDismissRequest = { pickingDate = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        state.selectedDateMillis?.let {
                            onChange(local.with(LocalDate.ofEpochDay(it / DAY_MILLIS)).toInstant())
                        }
                        pickingDate = false
                    },
                ) { Text(stringResource(R.string.action_done)) }
            },
            dismissButton = {
                TextButton(onClick = { pickingDate = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        ) {
            DatePicker(state = state)
        }
    }

    if (pickingTime) {
        val state = rememberTimePickerState(local.hour, local.minute, timeText.use24Hour)
        AlertDialog(
            onDismissRequest = { pickingTime = false },
            title = { Text(stringResource(R.string.plan_pick_time)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) { TimePicker(state = state) }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onChange(local.with(LocalTime.of(state.hour, state.minute)).toInstant())
                        pickingTime = false
                    },
                ) { Text(stringResource(R.string.action_done)) }
            },
            dismissButton = {
                TextButton(onClick = { pickingTime = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

@Composable
private fun RoutesHeader(preferences: Preferences, actions: PlanActions) {
    var menu by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = stringResource(R.string.plan_routes_header),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        Box {
            TextButton(onClick = { menu = true }) {
                Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.plan_sort))
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                val sorts = listOf(
                    JourneySort.DEPARTURE to R.string.plan_sort_departure,
                    JourneySort.ARRIVAL to R.string.plan_sort_arrival,
                    JourneySort.FEWEST_TRANSFERS to R.string.plan_sort_transfers,
                    JourneySort.LEAST_WALKING to R.string.plan_sort_walk,
                )
                for ((sort, label) in sorts) {
                    DropdownMenuItem(
                        text = { Text(stringResource(label)) },
                        trailingIcon = if (preferences.journeySort == sort) {
                            { Icon(Icons.Default.Check, contentDescription = stringResource(R.string.a11y_selected)) }
                        } else {
                            null
                        },
                        onClick = {
                            menu = false
                            actions.updatePreferences { it.copy(journeySort = sort) }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun MoreButton(text: String, icon: ImageVector, busy: Boolean, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(6.dp))
        }
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(4.dp))
        Text(text)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun JourneyCard(
    journey: Journey,
    highlights: List<JourneyHighlight>,
    overlay: MapOverlay?,
    preferences: Preferences,
    timeText: TimeText,
    now: Instant,
    onClick: () -> Unit,
) {
    val grey = MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        shape = RoundedCornerShape(14.dp),
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {},
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(14.dp)) {
            if (highlights.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (highlight in highlights) {
                        Text(
                            text = stringResource(
                                when (highlight) {
                                    JourneyHighlight.FASTEST -> R.string.plan_hl_fastest
                                    JourneyHighlight.FEWEST_TRANSFERS -> R.string.plan_hl_transfers
                                    JourneyHighlight.LEAST_WALKING -> R.string.plan_hl_walk
                                },
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier
                                .background(MaterialTheme.colorScheme.primary, CircleShape)
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${timeText.clock(journey.departure)} \u2192 ${timeText.clock(journey.arrival)}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = localizedDuration(journey.durationSeconds),
                    style = MaterialTheme.typography.titleMedium,
                    color = grey,
                )
            }

            // The legs in order: walks in minutes, buses by their badge.
            val stayAfter = journey.stopovers.map { it.afterLeg }.toSet()
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                journey.legs.forEachIndexed { index, leg ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (index > 0) {
                            val stayed = index - 1 in stayAfter
                            Icon(
                                if (stayed) Icons.Default.Place else Icons.Default.ChevronRight,
                                contentDescription = null,
                                tint = if (stayed) StopoverPurple else MaterialTheme.colorScheme.outline,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        when (leg) {
                            is JourneyLeg.Walk -> {
                                Icon(
                                    Icons.AutoMirrored.Filled.DirectionsWalk,
                                    contentDescription = stringResource(R.string.plan_walk_leg),
                                    tint = grey,
                                    modifier = Modifier.size(16.dp),
                                )
                                val seconds = leg.leg.end.epochSecond - leg.leg.start.epochSecond
                                Text(
                                    ceil(seconds / 60.0).toInt().toString(),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = grey,
                                )
                            }
                            is JourneyLeg.Ride -> RouteBadge(
                                routeId = leg.leg.routeId,
                                overlay = overlay,
                                palette = preferences.routePalette,
                                compact = true,
                            )
                        }
                    }
                }
            }

            if (journey.stopovers.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.plan_stops_named, journey.stopovers.joinToString(", ") { it.place.name }),
                    style = MaterialTheme.typography.bodySmall,
                    color = StopoverPurple,
                )
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (journey.transfers == 0) {
                        stringResource(R.string.plan_transfers_none)
                    } else {
                        pluralStringResource(R.plurals.plan_transfers_count, journey.transfers, journey.transfers)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = grey,
                )
                if (journey.walkingMeters > 0) {
                    Text(
                        text = "\u00B7 " + stringResource(
                            R.string.plan_walk_summary,
                            TimeText.distance(journey.walkingMeters, RegionUnits.imperial),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = grey,
                    )
                }
                if (journey.usesLiveData) {
                    Mark(Icons.Default.Sensors, stringResource(R.string.label_live), StatusColors.onTime)
                }
                if (journey.transferBuffersSeconds.any { it < TIGHT_TRANSFER_SECONDS }) {
                    Mark(Icons.Default.Warning, stringResource(R.string.plan_tight_transfer), StatusColors.late)
                }
            }

            journey.rides.firstOrNull()?.let { first ->
                val minutes = ((first.depart.epochSecond - now.epochSecond) / 60L).toInt()
                Text(
                    text = if (minutes <= 0) {
                        stringResource(R.string.plan_first_bus_now)
                    } else {
                        stringResource(R.string.plan_first_bus_in, minutes, first.fromStop.name)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = grey,
                )
            }
        }
    }
}

@Composable
private fun Mark(icon: ImageVector, text: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = color)
    }
}
