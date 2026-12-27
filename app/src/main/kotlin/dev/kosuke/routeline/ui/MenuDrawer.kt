package dev.kosuke.routeline.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.AltRoute
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.Feedback
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.kosuke.routeline.R

/** Floating hamburger menu button for phone (`< 700dp`) layouts. */
@Composable
fun MenuButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    SmallFloatingActionButton(
        onClick = onClick,
        shape = CircleShape,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = modifier.size(48.dp),
    ) {
        Icon(imageVector = Icons.Default.Menu, contentDescription = stringResource(R.string.nav_menu))
    }
}

/** A panel that slides in from the left with the app's modes and shortcuts. */
@Composable
fun RoutelineDrawerContent(
    mode: AppMode,
    alertCount: Int,
    onSelectMode: (AppMode) -> Unit,
    onOpenRoutes: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ModalDrawerSheet(modifier = modifier.fillMaxHeight().widthIn(max = 304.dp)) {
        Column(modifier = Modifier.fillMaxHeight()) {
            Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 22.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(Brush.linearGradient(listOf(Color(0xFF2E80ED), Color(0xFF0A2E82)))),
                    ) {
                        Icon(Icons.Default.DirectionsBus, contentDescription = null, tint = Color.White)
                    }
                    Column {
                        Text(
                            stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            stringResource(R.string.app_tagline),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                ModeItem(Icons.Default.Map, R.string.nav_map, R.string.nav_map_detail, mode == AppMode.MAP) {
                    onSelectMode(AppMode.MAP)
                }
                ModeItem(
                    Icons.Default.Feedback,
                    R.string.nav_service_info,
                    R.string.nav_service_info_detail,
                    mode == AppMode.INFO,
                    badge = alertCount,
                ) { onSelectMode(AppMode.INFO) }
                ModeItem(Icons.AutoMirrored.Filled.AltRoute, R.string.nav_plan_trip, R.string.nav_plan_trip_detail, mode == AppMode.PLAN) {
                    onSelectMode(AppMode.PLAN)
                }

                HorizontalDivider(modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))

                ShortcutItem(Icons.Default.FilterList, R.string.nav_routes, onOpenRoutes)
                ShortcutItem(Icons.Default.Search, R.string.nav_find_stop, onOpenSearch)
                ShortcutItem(Icons.Default.Settings, R.string.nav_settings, onOpenSettings)
            }
            Text(
                text = stringResource(R.string.nav_footer_credit),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
            )
        }
    }
}

@Composable
private fun ModeItem(
    icon: ImageVector,
    title: Int,
    detail: Int,
    selected: Boolean,
    badge: Int = 0,
    onClick: () -> Unit,
) {
    NavigationDrawerItem(
        icon = { Icon(icon, contentDescription = null) },
        label = {
            Column(modifier = Modifier.padding(vertical = 6.dp)) {
                Text(stringResource(title))
                Text(
                    stringResource(detail),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        badge = if (badge > 0) {
            { Badge(containerColor = StatusColors.late, contentColor = Color.White) { Text(badge.toString()) } }
        } else if (selected) {
            { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
        } else {
            null
        },
        selected = selected,
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.padding(horizontal = 12.dp).heightIn(min = 56.dp),
    )
}

@Composable
private fun ShortcutItem(icon: ImageVector, title: Int, onClick: () -> Unit) {
    NavigationDrawerItem(
        icon = { Icon(icon, contentDescription = null) },
        label = { Text(stringResource(title)) },
        selected = false,
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.padding(horizontal = 12.dp),
    )
}
