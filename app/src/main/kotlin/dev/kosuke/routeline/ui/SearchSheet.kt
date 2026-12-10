package dev.kosuke.routeline.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.NearMe
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.kosuke.routeline.R
import dev.kosuke.routeline.map.MapOverlay
import dev.kosuke.routeline.map.MapOverlayData
import dev.kosuke.routeline.support.Preferences
import dev.kosuke.routeline.support.RoutePalette

/**
 * Offline search sheet for stops (by name or code) and routes (by short or long name),
 * showing Favorites, Recent stops, and Nearby stops when the query is empty.
 */
@Composable
fun SearchSheet(
    overlay: MapOverlay?,
    preferences: Preferences,
    nearbyStopIds: List<String>,
    isDark: Boolean,
    onSelectStop: (String) -> Unit,
    onSelectRoute: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val trimmed = query.trim()

    val favoriteStops = remember(preferences.favoriteStops, overlay) {
        preferences.favoriteStops.mapNotNull { overlay?.stops?.get(it) }.sortedBy { it.name }
    }
    val recentStops = remember(preferences.recentStops, overlay) {
        preferences.recentStops.mapNotNull { overlay?.stops?.get(it) }
    }
    val nearbyStops = remember(nearbyStopIds, overlay) {
        nearbyStopIds.mapNotNull { overlay?.stops?.get(it) }
    }

    val matchingRoutes = remember(trimmed, overlay) {
        if (trimmed.isEmpty() || overlay == null) {
            emptyList()
        } else {
            overlay.orderedRoutes.filter { r ->
                r.shortName.contains(trimmed, ignoreCase = true) ||
                    r.longName.contains(trimmed, ignoreCase = true)
            }
        }
    }
    val matchingStops = remember(trimmed, overlay) {
        if (trimmed.isEmpty() || overlay == null) {
            emptyList()
        } else {
            overlay.data.stops.filter { s ->
                s.name.contains(trimmed, ignoreCase = true) ||
                    s.code.contains(trimmed, ignoreCase = true)
            }.take(60)
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Text(
                text = stringResource(R.string.search_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.action_close),
                )
            }
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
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
            placeholder = { Text(stringResource(R.string.search_hint)) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
        )

        HorizontalDivider(modifier = Modifier.padding(top = 8.dp))

        LazyColumn(
            contentPadding = PaddingValues(vertical = 8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (trimmed.isEmpty()) {
                if (favoriteStops.isNotEmpty()) {
                    item(key = "sec-fav") {
                        SearchSectionHeader(stringResource(R.string.search_favorites))
                    }
                    items(favoriteStops, key = { "fav-${it.id}" }) { stop ->
                        SearchStopRow(
                            stop = stop,
                            overlay = overlay,
                            palette = preferences.routePalette,
                            isDark = isDark,
                            icon = Icons.Default.Star,
                            iconTint = Color(0xFFF59E0B),
                            onClick = { onSelectStop(stop.id) },
                        )
                    }
                }
                if (recentStops.isNotEmpty()) {
                    item(key = "sec-recent") {
                        SearchSectionHeader(stringResource(R.string.search_recent_stops))
                    }
                    items(recentStops, key = { "rec-${it.id}" }) { stop ->
                        SearchStopRow(
                            stop = stop,
                            overlay = overlay,
                            palette = preferences.routePalette,
                            isDark = isDark,
                            icon = Icons.Default.History,
                            iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                            onClick = { onSelectStop(stop.id) },
                        )
                    }
                }
                if (nearbyStops.isNotEmpty()) {
                    item(key = "sec-nearby") {
                        SearchSectionHeader(stringResource(R.string.search_nearby_stops))
                    }
                    items(nearbyStops, key = { "near-${it.id}" }) { stop ->
                        SearchStopRow(
                            stop = stop,
                            overlay = overlay,
                            palette = preferences.routePalette,
                            isDark = isDark,
                            icon = Icons.Default.NearMe,
                            iconTint = MaterialTheme.colorScheme.primary,
                            onClick = { onSelectStop(stop.id) },
                        )
                    }
                }
            } else {
                if (matchingRoutes.isEmpty() && matchingStops.isEmpty()) {
                    item(key = "no-results") {
                        Text(
                            text = stringResource(R.string.search_no_results),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(24.dp),
                        )
                    }
                }
                if (matchingRoutes.isNotEmpty()) {
                    item(key = "sec-routes") {
                        SearchSectionHeader(stringResource(R.string.search_matching_routes))
                    }
                    items(matchingRoutes, key = { "r-${it.id}" }) { route ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectRoute(route.id) }
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                                .semantics(mergeDescendants = true) {},
                        ) {
                            RouteBadge(
                                routeId = route.id,
                                overlay = overlay,
                                palette = preferences.routePalette,
                                isDark = isDark,
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = route.longName.ifBlank { route.shortName },
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                    }
                }
                if (matchingStops.isNotEmpty()) {
                    item(key = "sec-stops") {
                        SearchSectionHeader(stringResource(R.string.search_matching_stops))
                    }
                    items(matchingStops, key = { "s-${it.id}" }) { stop ->
                        SearchStopRow(
                            stop = stop,
                            overlay = overlay,
                            palette = preferences.routePalette,
                            isDark = isDark,
                            icon = Icons.Default.Place,
                            iconTint = MaterialTheme.colorScheme.primary,
                            onClick = { onSelectStop(stop.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .semantics { heading() },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchStopRow(
    stop: MapOverlayData.StopInfo,
    overlay: MapOverlay?,
    palette: RoutePalette,
    isDark: Boolean,
    icon: ImageVector,
    iconTint: Color,
    onClick: () -> Unit,
) {
    val routes = overlay?.network?.routesByStop?.get(stop.id).orEmpty().take(5)
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .semantics(mergeDescendants = true) {},
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = iconTint, modifier = Modifier.padding(top = 2.dp))
        Spacer(modifier = Modifier.width(12.dp))
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.weight(1f),
        ) {
            Text(
                text = stop.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (stop.code.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.stop_code_format, stop.code),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (routes.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    for (rId in routes) {
                        RouteBadge(
                            routeId = rId,
                            overlay = overlay,
                            palette = palette,
                            isDark = isDark,
                        )
                    }
                }
            }
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
}
