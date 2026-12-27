package dev.kosuke.routeline.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.Coordinate
import dev.kosuke.routeline.core.Geometry
import dev.kosuke.routeline.map.MapOverlay
import dev.kosuke.routeline.map.MapOverlayData
import dev.kosuke.routeline.support.Preferences

private const val NEARBY_METERS = 800.0
private const val NEARBY_STOPS = 6
private const val SEARCH_RESULTS = 60

/** Find a stop by name or by the number printed on its sign. */
@Composable
fun SearchSheet(
    overlay: MapOverlay?,
    preferences: Preferences,
    userLocation: Coordinate?,
    onSelectStop: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val needle = query.trim()
    val stops = overlay?.data?.stops.orEmpty()

    Column(modifier = modifier.fillMaxSize()) {
        SettingsPageBar(stringResource(R.string.search_title), onClose)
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
            placeholder = { Text(stringResource(R.string.search_hint)) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        )

        LazyColumn(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            fun section(key: String, title: Int, list: List<MapOverlayData.StopInfo>) {
                if (list.isEmpty()) return
                item(key = key) {
                    Text(
                        text = stringResource(title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 14.dp, bottom = 4.dp).semantics { heading() },
                    )
                }
                rows(key, list, overlay, preferences, onSelectStop)
            }

            if (needle.isEmpty()) {
                val favorites = preferences.favoriteStops.mapNotNull { overlay?.stops?.get(it) }
                val recents = preferences.recentStops.filterNot { it in preferences.favoriteStops }
                    .mapNotNull { overlay?.stops?.get(it) }
                val nearby = if (userLocation == null) {
                    emptyList()
                } else {
                    stops.map { it to Geometry.distance(userLocation, Coordinate(it.latitude, it.longitude)) }
                        .filter { it.second < NEARBY_METERS }
                        .sortedBy { it.second }
                        .take(NEARBY_STOPS)
                        .map { it.first }
                }
                section("favorites", R.string.search_favorites, favorites)
                section("recent", R.string.search_recent_stops, recents)
                section("nearby", R.string.search_nearby_stops, nearby)
                if (favorites.isEmpty() && recents.isEmpty() && nearby.isEmpty()) {
                    item(key = "hint") { SheetNote(stringResource(R.string.search_empty_hint)) }
                }
            } else {
                val results = stops
                    .filter { it.name.contains(needle, ignoreCase = true) || it.code.startsWith(needle, ignoreCase = true) }
                    .sortedWith(compareBy({ it.name }, { it.code }))
                    .take(SEARCH_RESULTS)
                if (results.isEmpty()) {
                    item(key = "none") { SheetNote(stringResource(R.string.search_no_results_for, needle)) }
                } else {
                    rows("result", results, overlay, preferences, onSelectStop)
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.rows(
    keyPrefix: String,
    list: List<MapOverlayData.StopInfo>,
    overlay: MapOverlay?,
    preferences: Preferences,
    onSelectStop: (String) -> Unit,
) {
    if (overlay == null) return
    items(list, key = { "$keyPrefix-${it.id}" }) { stop ->
        StopListRow(stop = stop, overlay = overlay, preferences = preferences, onClick = { onSelectStop(stop.id) })
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
    }
}
