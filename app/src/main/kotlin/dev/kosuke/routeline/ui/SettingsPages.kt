package dev.kosuke.routeline.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.PlanPoint
import dev.kosuke.routeline.map.MapOverlay
import dev.kosuke.routeline.support.PlaceKind
import dev.kosuke.routeline.support.Preferences
import dev.kosuke.routeline.support.RegionUnits
import dev.kosuke.routeline.support.SavedTrip
import dev.kosuke.routeline.support.StoredPlace
import dev.kosuke.routeline.support.TimeText
import dev.kosuke.routeline.support.WalkSpeed

/** What the pages under Settings can do to what the rider saved. */
data class SavedDataActions(
    val moveFavoriteStop: (Int, Int) -> Unit,
    val removeFavoriteStop: (String) -> Unit,
    val updatePlace: (String, String?, PlaceKind?, PlanPoint?) -> Unit,
    val removePlace: (String) -> Unit,
    val moveSavedTrip: (Int, Int) -> Unit,
    val removeSavedTrip: (String) -> Unit,
    val clearRecentTrips: () -> Unit,
)

/** The trip planner's options, shown under Settings and from the planner. */
@Composable
internal fun PlanOptionsForm(preferences: Preferences, onUpdatePreferences: ((Preferences) -> Preferences) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsSection(stringResource(R.string.options_walking)) {
            SettingPickerRow(
                title = stringResource(R.string.settings_walk_speed),
                options = listOf(
                    WalkSpeed.SLOW to stringResource(R.string.settings_walk_slow),
                    WalkSpeed.NORMAL to stringResource(R.string.settings_walk_normal),
                    WalkSpeed.FAST to stringResource(R.string.settings_walk_fast),
                ),
                selected = preferences.walkSpeed,
                onSelect = { speed -> onUpdatePreferences { it.copy(walkSpeed = speed) } },
            )
            SettingPickerRow(
                title = stringResource(R.string.settings_max_walk),
                options = listOf(400, 800, 1_200, 2_000)
                    .map { it to TimeText.distance(it.toDouble(), RegionUnits.imperial) },
                selected = preferences.maxWalkMeters,
                onSelect = { meters -> onUpdatePreferences { it.copy(maxWalkMeters = meters) } },
            )
        }
        SettingsSection(stringResource(R.string.options_transfers)) {
            SettingPickerRow(
                title = stringResource(R.string.settings_max_transfers),
                options = listOf(0 to stringResource(R.string.options_direct_only), 1 to "1", 2 to "2", 3 to "3"),
                selected = preferences.maxTransfers,
                onSelect = { count -> onUpdatePreferences { it.copy(maxTransfers = count) } },
            )
            SettingPickerRow(
                title = stringResource(R.string.settings_transfer_buffer),
                options = listOf(60, 180, 300).map { it to stringResource(R.string.duration_minutes_short, it / 60) },
                selected = preferences.transferSeconds,
                onSelect = { seconds -> onUpdatePreferences { it.copy(transferSeconds = seconds) } },
            )
        }
        SettingsSection(null) {
            SettingSwitchRow(
                title = stringResource(R.string.settings_accessible_only),
                checked = preferences.accessibleOnly,
                onCheckedChange = { on -> onUpdatePreferences { it.copy(accessibleOnly = on) } },
            )
        }
        SettingsSection(stringResource(R.string.options_reminders)) {
            SettingPickerRow(
                title = stringResource(R.string.settings_reminder_lead),
                options = listOf(2, 5, 10, 15).map { it to stringResource(R.string.duration_minutes_short, it) },
                selected = preferences.reminderLeadMinutes,
                onSelect = { minutes -> onUpdatePreferences { it.copy(reminderLeadMinutes = minutes) } },
            )
        }
    }
}

@Composable
internal fun TripOptionsScreen(
    preferences: Preferences,
    onUpdatePreferences: ((Preferences) -> Preferences) -> Unit,
    onBack: () -> Unit,
    onClose: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        SettingsPageBar(stringResource(R.string.settings_trip_options), onClose, onBack)
        LazyColumn(contentPadding = PaddingValues(16.dp), modifier = Modifier.fillMaxSize()) {
            item { PlanOptionsForm(preferences, onUpdatePreferences) }
        }
    }
}

/** The stops the rider starred, in the order they choose; the stop search lists them in the same order. */
@Composable
internal fun FavoriteStopsScreen(
    preferences: Preferences,
    overlay: MapOverlay?,
    actions: SavedDataActions,
    onBack: () -> Unit,
    onClose: () -> Unit,
) {
    val stops = preferences.favoriteStops
    Column(modifier = Modifier.fillMaxSize()) {
        SettingsPageBar(stringResource(R.string.settings_favorite_stops), onClose, onBack)
        LazyColumn(contentPadding = PaddingValues(16.dp), modifier = Modifier.fillMaxSize()) {
            item {
                SettingsSection(null) {
                    if (stops.isEmpty()) {
                        SheetNote(stringResource(R.string.favorites_empty))
                    }
                    stops.forEachIndexed { index, id ->
                        val stop = overlay?.stops?.get(id)
                        ReorderableRow(
                            title = stop?.name ?: id,
                            detail = stop?.code?.takeIf { it.isNotEmpty() }
                                ?.let { stringResource(R.string.stop_code_format, it) },
                            icon = Icons.Default.Star,
                            onMoveUp = if (index > 0) ({ actions.moveFavoriteStop(index, index - 1) }) else null,
                            onMoveDown = if (index < stops.lastIndex) ({ actions.moveFavoriteStop(index, index + 1) }) else null,
                            onDelete = { actions.removeFavoriteStop(id) },
                        )
                    }
                }
            }
        }
    }
}

internal fun PlaceKind.icon(): ImageVector = when (this) {
    PlaceKind.HOME -> Icons.Default.Home
    PlaceKind.WORK -> Icons.Default.Work
    PlaceKind.OTHER -> Icons.Default.Star
}

/** Saved places, saved trips and recent trips, with a page to change one place. */
@Composable
internal fun SavedPlacesScreen(
    preferences: Preferences,
    actions: SavedDataActions,
    placePicker: @Composable (onPick: (PlanPoint) -> Unit, onDismiss: () -> Unit) -> Unit,
    onBack: () -> Unit,
    onClose: () -> Unit,
) {
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    val editing = preferences.savedPlaces.firstOrNull { it.id == editingId }
    BackHandler(enabled = editing != null) { editingId = null }

    if (editing != null) {
        SavedPlaceEditor(
            place = editing,
            actions = actions,
            placePicker = placePicker,
            onBack = { editingId = null },
            onClose = onClose,
        )
        return
    }

    val myLocation = stringResource(R.string.plan_my_location)
    Column(modifier = Modifier.fillMaxSize()) {
        SettingsPageBar(stringResource(R.string.settings_saved_places), onClose, onBack)
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item {
                SettingsSection(stringResource(R.string.settings_saved_places)) {
                    if (preferences.savedPlaces.isEmpty()) {
                        SheetNote(stringResource(R.string.places_empty))
                    }
                    for (place in preferences.savedPlaces) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { editingId = place.id }
                                .heightIn(min = 48.dp)
                                .padding(vertical = 8.dp),
                        ) {
                            Icon(place.kind.icon(), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(place.name, style = MaterialTheme.typography.bodyMedium)
                                if (place.stopId != null) {
                                    Text(
                                        stringResource(R.string.places_bus_stop),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Icon(Icons.Default.ChevronRight, contentDescription = null)
                        }
                    }
                }
            }
            item {
                SettingsSection(stringResource(R.string.plan_saved_trips)) {
                    val trips = preferences.savedTrips
                    if (trips.isEmpty()) {
                        SheetNote(stringResource(R.string.places_no_saved_trips))
                    }
                    trips.forEachIndexed { index, trip ->
                        ReorderableRow(
                            title = trip.title(myLocation),
                            detail = null,
                            icon = Icons.Default.Star,
                            onMoveUp = if (index > 0) ({ actions.moveSavedTrip(index, index - 1) }) else null,
                            onMoveDown = if (index < trips.lastIndex) ({ actions.moveSavedTrip(index, index + 1) }) else null,
                            onDelete = { actions.removeSavedTrip(trip.id) },
                        )
                    }
                }
            }
            item {
                SettingsSection(null) {
                    TextButton(onClick = actions.clearRecentTrips, enabled = preferences.recentTrips.isNotEmpty()) {
                        Text(
                            stringResource(R.string.places_clear_recent),
                            color = if (preferences.recentTrips.isNotEmpty()) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }
        }
    }
}

/** "From → via → To", as the trip is listed. */
internal fun SavedTrip.title(myLocationLabel: String): String =
    (listOf(from) + vias.map { it.end } + to)
        .joinToString(" \u2192 ") { it.toChoice().displayName(myLocationLabel) }

@Composable
private fun SavedPlaceEditor(
    place: StoredPlace,
    actions: SavedDataActions,
    placePicker: @Composable (onPick: (PlanPoint) -> Unit, onDismiss: () -> Unit) -> Unit,
    onBack: () -> Unit,
    onClose: () -> Unit,
) {
    var name by remember(place.id) { mutableStateOf(place.name) }
    var choosing by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxSize()) {
        SettingsPageBar(place.name, onClose, onBack)
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item {
                SettingsSection(null) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = {
                            name = it
                            if (it.isNotBlank()) actions.updatePlace(place.id, it, null, null)
                        },
                        label = { Text(stringResource(R.string.places_name)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    )
                    SettingPickerRow(
                        title = stringResource(R.string.places_kind),
                        options = listOf(
                            PlaceKind.HOME to stringResource(R.string.plan_picker_home),
                            PlaceKind.WORK to stringResource(R.string.plan_picker_work),
                            PlaceKind.OTHER to stringResource(R.string.place_kind_other),
                        ),
                        selected = place.kind,
                        onSelect = { actions.updatePlace(place.id, null, it, null) },
                    )
                }
            }
            item {
                SettingsSection(null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { choosing = true }
                            .padding(vertical = 10.dp),
                    ) {
                        Text(stringResource(R.string.places_change_location), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            stringResource(if (place.stopId == null) R.string.places_a_point else R.string.places_a_stop),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            item {
                SettingsSection(null) {
                    TextButton(
                        onClick = {
                            actions.removePlace(place.id)
                            onBack()
                        },
                    ) {
                        Text(stringResource(R.string.places_delete), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
    if (choosing) {
        placePicker(
            { point ->
                actions.updatePlace(place.id, null, null, point)
                choosing = false
            },
            { choosing = false },
        )
    }
}

/** A row of a list the rider orders: a menu moves it or takes it out. */
@Composable
private fun ReorderableRow(
    title: String,
    detail: String?,
    icon: ImageVector,
    onMoveUp: (() -> Unit)?,
    onMoveDown: (() -> Unit)?,
    onDelete: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 4.dp),
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            if (detail != null) {
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Box {
            IconButton(onClick = { open = true }) {
                Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.action_more_for, title))
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                val item: @Composable (Int, () -> Unit) -> Unit = { label, action ->
                    DropdownMenuItem(
                        text = { Text(stringResource(label)) },
                        onClick = {
                            open = false
                            action()
                        },
                    )
                }
                if (onMoveUp != null) item(R.string.action_move_up, onMoveUp)
                if (onMoveDown != null) item(R.string.action_move_down, onMoveDown)
                item(R.string.action_remove, onDelete)
            }
        }
    }
}
