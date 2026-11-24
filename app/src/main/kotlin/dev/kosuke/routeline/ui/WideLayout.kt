package dev.kosuke.routeline.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.AltRoute
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.kosuke.routeline.R

/** Top-level workspace mode across phone drawer and tablet wide rail. */
enum class AppMode {
    MAP,
    INFO,
    PLAN,
}

/**
 * Pure layout geometry rules for adaptive wide (`>= 700dp` regular) vs phone (`< 700dp` or compact)
 * presentation, keeping the underlying [dev.kosuke.routeline.map.MapContainer] permanently mounted.
 */
object WideLayout {
    const val THRESHOLD_DP: Double = 700.0
    const val RAIL_WIDTH_DP: Double = 56.0
    const val RAIL_MARGIN_DP: Double = 12.0
    const val GAP_DP: Double = 8.0

    val panelOriginDp: Double = RAIL_MARGIN_DP + RAIL_WIDTH_DP + GAP_DP

    fun isWide(widthDp: Double, isCompact: Boolean = false): Boolean =
        !isCompact && widthDp >= THRESHOLD_DP

    fun panelWidthDp(widthDp: Double): Double =
        if (widthDp >= 900.0) 380.0 else 340.0

    fun leadingInsetDp(widthDp: Double): Double =
        panelOriginDp + panelWidthDp(widthDp) + GAP_DP

    fun showsPanel(mode: AppMode, hasSheet: Boolean): Boolean =
        mode != AppMode.MAP || hasSheet
}

/** Floating left pill navigation rail for wide tablet / landscape layouts (`>= 700dp`). */
@Composable
fun WideRail(
    mode: AppMode,
    alertCount: Int,
    onSelectMode: (AppMode) -> Unit,
    onOpenRoutes: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        tonalElevation = 8.dp,
        shadowElevation = 6.dp,
        modifier = modifier.width(WideLayout.RAIL_WIDTH_DP.dp),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(vertical = 10.dp),
        ) {
            RailButton(
                icon = Icons.Default.Map,
                label = stringResource(R.string.nav_map),
                selected = mode == AppMode.MAP,
                onClick = { onSelectMode(AppMode.MAP) },
            )
            RailButton(
                icon = Icons.Default.Info,
                label = stringResource(R.string.nav_service_info),
                selected = mode == AppMode.INFO,
                badgeCount = alertCount,
                onClick = { onSelectMode(AppMode.INFO) },
            )
            RailButton(
                icon = Icons.AutoMirrored.Filled.AltRoute,
                label = stringResource(R.string.nav_plan_trip),
                selected = mode == AppMode.PLAN,
                onClick = { onSelectMode(AppMode.PLAN) },
            )

            HorizontalDivider(modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp))

            RailButton(
                icon = Icons.Default.DirectionsBus,
                label = stringResource(R.string.nav_routes),
                selected = false,
                onClick = onOpenRoutes,
            )
            RailButton(
                icon = Icons.Default.Search,
                label = stringResource(R.string.nav_find_stop),
                selected = false,
                onClick = onOpenSearch,
            )

            HorizontalDivider(modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp))

            RailButton(
                icon = Icons.Default.Settings,
                label = stringResource(R.string.nav_settings),
                selected = false,
                onClick = onOpenSettings,
            )
        }
    }
}

@Composable
private fun RailButton(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    badgeCount: Int = 0,
    onClick: () -> Unit,
) {
    val selectedText = stringResource(R.string.a11y_selected)
    val colors = if (selected) {
        IconButtonDefaults.filledIconButtonColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    } else {
        IconButtonDefaults.iconButtonColors(
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    IconButton(
        onClick = onClick,
        colors = colors,
        modifier = Modifier
            .size(48.dp)
            .semantics {
                contentDescription = label
                if (selected) {
                    stateDescription = selectedText
                }
            },
    ) {
        if (badgeCount > 0) {
            BadgedBox(
                badge = {
                    Badge {
                        Text(text = badgeCount.coerceAtMost(99).toString())
                    }
                },
            ) {
                Icon(imageVector = icon, contentDescription = null)
            }
        } else {
            Icon(imageVector = icon, contentDescription = null)
        }
    }
}

/** Floating rounded left side card hosting Info, Plan, or detail sheets in wide layout. */
@Composable
fun WidePanel(
    hasDetailSheet: Boolean,
    onPutAwayDetail: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        tonalElevation = 8.dp,
        shadowElevation = 10.dp,
        modifier = modifier,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (hasDetailSheet) {
                Row(
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 2.dp),
                ) {
                    TextButton(onClick = onPutAwayDetail) {
                        Text(
                            text = stringResource(R.string.wide_put_away),
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                HorizontalDivider()
            }
            Box(modifier = Modifier.fillMaxSize()) {
                content()
            }
        }
    }
}
