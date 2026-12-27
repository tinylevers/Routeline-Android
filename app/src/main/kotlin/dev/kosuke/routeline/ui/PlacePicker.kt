package dev.kosuke.routeline.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.Coordinate
import dev.kosuke.routeline.core.PlanPoint
import dev.kosuke.routeline.map.MapOverlay
import dev.kosuke.routeline.map.MapOverlayData
import dev.kosuke.routeline.plan.MadisonPlaceGeocoder
import dev.kosuke.routeline.plan.PlaceChoice
import dev.kosuke.routeline.support.PlaceKind
import dev.kosuke.routeline.support.Preferences
import kotlinx.coroutines.delay

private const val PLACE_SEARCH_MINIMUM = 3
private const val PLACE_SEARCH_PAUSE_MS = 450L
private const val STOP_RESULTS = 15

internal fun MapOverlayData.StopInfo.toPlanPoint(): PlanPoint =
    PlanPoint(name = name, coordinate = Coordinate(latitude, longitude), stopId = id)

/** Choose a place: the rider's location, a saved place, a stop, or (with a connection) a place found by name. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PlacePickerDialog(
    title: String,
    allowsMyLocation: Boolean,
    overlay: MapOverlay?,
    preferences: Preferences,
    isOnline: Boolean,
    locationDenied: Boolean,
    onRequestLocationPermission: () -> Unit,
    onSavePlace: (PlanPoint, PlaceKind) -> Unit,
    onPick: (PlaceChoice) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val geocoder = remember(context) { MadisonPlaceGeocoder(context) }
    var query by rememberSaveable { mutableStateOf("") }
    var places by remember { mutableStateOf<List<PlanPoint>>(emptyList()) }
    var searched by remember { mutableStateOf(false) }
    val trimmed = query.trim()

    LaunchedEffect(trimmed) {
        places = emptyList()
        searched = trimmed.length < PLACE_SEARCH_MINIMUM
        if (trimmed.length < PLACE_SEARCH_MINIMUM) return@LaunchedEffect
        delay(PLACE_SEARCH_PAUSE_MS)
        places = geocoder.search(trimmed)
        searched = true
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                SettingsPageBar(title, onClose = onDismiss)
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = if (query.isNotEmpty()) {
                        {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Default.Clear, contentDescription = stringResource(R.string.action_clear))
                            }
                        }
                    } else {
                        null
                    },
                    placeholder = { Text(stringResource(R.string.plan_picker_search_hint)) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Search),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                )

                LazyColumn(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                    fun header(key: String, text: Int) {
                        item(key = key) {
                            Text(
                                text = stringResource(text),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 14.dp, bottom = 4.dp).semantics { heading() },
                            )
                        }
                    }
                    fun stopRows(keyPrefix: String, stops: List<MapOverlayData.StopInfo>) {
                        items(stops, key = { "$keyPrefix-${it.id}" }) { stop ->
                            SaveablePlace(stop.toPlanPoint(), onSavePlace) { openMenu ->
                                StopListRow(
                                    stop = stop,
                                    overlay = overlay ?: return@SaveablePlace,
                                    preferences = preferences,
                                    onClick = { onPick(PlaceChoice.Point(stop.toPlanPoint())) },
                                    onLongClick = openMenu,
                                    onLongClickLabel = stringResource(R.string.plan_picker_save_place),
                                )
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        }
                    }

                    if (trimmed.isEmpty()) {
                        if (allowsMyLocation) {
                            item(key = "my-location") {
                                PlaceRow(Icons.Default.MyLocation, stringResource(R.string.plan_my_location)) {
                                    onRequestLocationPermission()
                                    onPick(PlaceChoice.MyLocation)
                                }
                                if (locationDenied) SheetNote(stringResource(R.string.plan_location_denied))
                            }
                        }
                        // Home and work first, then the other places by name.
                        val saved = preferences.savedPlaces.sortedWith(compareBy({ it.kind == PlaceKind.OTHER }, { it.name }))
                        if (saved.isNotEmpty()) {
                            header("saved", R.string.plan_picker_saved_places)
                            items(saved, key = { "saved-${it.id}" }) { place ->
                                PlaceRow(place.kind.icon(), place.name) { onPick(PlaceChoice.Point(place.toPlanPoint())) }
                            }
                        }
                        val favorites = preferences.favoriteStops.mapNotNull { overlay?.stops?.get(it) }
                        if (favorites.isNotEmpty()) {
                            header("favorites", R.string.settings_favorite_stops)
                            stopRows("favorite", favorites)
                        }
                        val recents = preferences.recentStops.filterNot { it in preferences.favoriteStops }
                            .mapNotNull { overlay?.stops?.get(it) }
                        if (recents.isNotEmpty()) {
                            header("recents", R.string.plan_picker_recent)
                            stopRows("recent", recents)
                        }
                        if (favorites.isEmpty() && recents.isEmpty()) {
                            item(key = "hint") { SheetNote(stringResource(R.string.plan_picker_empty_hint)) }
                        }
                    } else {
                        val stops = overlay?.data?.stops.orEmpty()
                            .filter { it.name.contains(trimmed, ignoreCase = true) || it.code.startsWith(trimmed) }
                            .sortedWith(compareBy({ it.name }, { it.code }))
                            .take(STOP_RESULTS)
                        if (stops.isNotEmpty()) {
                            header("stops", R.string.plan_picker_stops)
                            stopRows("stop", stops)
                        }
                        header("places", R.string.plan_picker_geocoder_places)
                        if (places.isEmpty()) {
                            item(key = "places-status") {
                                SheetNote(
                                    stringResource(
                                        when {
                                            !isOnline -> R.string.plan_picker_needs_connection
                                            searched -> R.string.plan_picker_no_places
                                            else -> R.string.plan_picker_searching
                                        },
                                    ),
                                )
                            }
                        }
                        items(places.size, key = { "place-$it-${places[it].name}" }) { index ->
                            val point = places[index]
                            SaveablePlace(point, onSavePlace) { openMenu ->
                                PlaceRow(Icons.Default.Place, point.name, onLongClick = openMenu) {
                                    onPick(PlaceChoice.Point(point))
                                }
                            }
                        }
                        // What is typed leaves the phone, so say where it goes.
                        item(key = "places-source") { SheetNote(stringResource(R.string.plan_picker_source)) }
                    }
                }
            }
        }
    }
}

/** A row that a long press can save as home, work or a favourite place. */
@Composable
internal fun SaveablePlace(
    point: PlanPoint,
    onSavePlace: (PlanPoint, PlaceKind) -> Unit,
    content: @Composable (openMenu: () -> Unit) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        content { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            val choices = listOf(
                PlaceKind.HOME to R.string.plan_picker_save_home,
                PlaceKind.WORK to R.string.plan_picker_save_work,
                PlaceKind.OTHER to R.string.plan_picker_save_place,
            )
            for ((kind, label) in choices) {
                DropdownMenuItem(
                    text = { Text(stringResource(label)) },
                    leadingIcon = { Icon(kind.icon(), contentDescription = null, modifier = Modifier.size(18.dp)) },
                    onClick = {
                        open = false
                        onSavePlace(point, kind)
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlaceRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    name: String,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
                onLongClickLabel = if (onLongClick != null) stringResource(R.string.plan_picker_save_place) else null,
            )
            .heightIn(min = 48.dp)
            .padding(horizontal = 4.dp, vertical = 8.dp),
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(name, style = MaterialTheme.typography.bodyLarge)
    }
}
