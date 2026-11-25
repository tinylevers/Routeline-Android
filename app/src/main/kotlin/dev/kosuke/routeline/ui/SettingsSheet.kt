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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.Schedule
import dev.kosuke.routeline.map.FocusStyle
import dev.kosuke.routeline.map.MapOverlay
import dev.kosuke.routeline.support.AppLanguage
import dev.kosuke.routeline.support.AppearanceMode
import dev.kosuke.routeline.support.ArrivalStyle
import dev.kosuke.routeline.support.ClockFormat
import dev.kosuke.routeline.support.MarkerSize
import dev.kosuke.routeline.support.PlaceKind
import dev.kosuke.routeline.support.Preferences
import dev.kosuke.routeline.support.RoutePalette
import dev.kosuke.routeline.support.StopVisibility
import dev.kosuke.routeline.support.TimeText
import dev.kosuke.routeline.support.WalkSpeed
import kotlin.math.roundToInt

/**
 * Full native Material 3 settings screen covering Appearance, Map, Live buses,
 * Times, Behavior & Language, Route Watch Notifications, Trip planner options,
 * Timetable refresh, Credits & Licences, and Reset settings.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsSheet(
    preferences: Preferences,
    schedule: Schedule?,
    overlay: MapOverlay?,
    isRefreshingTimetable: Boolean,
    isDark: Boolean,
    onUpdatePreferences: ((Preferences) -> Preferences) -> Unit,
    onChangeLanguage: (AppLanguage) -> Unit,
    onEnsureNotificationPermission: (onGranted: () -> Unit) -> Unit,
    onOpenDataSettings: () -> Unit,
    onRefreshTimetable: () -> Unit,
    onRemoveSavedPlace: (String) -> Unit,
    onOpenLicenses: () -> Unit,
    onResetSettings: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showWatchedRoutesDialog by remember { mutableStateOf(false) }
    var showSavedPlacesDialog by remember { mutableStateOf(false) }
    var showResetConfirm by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_close))
            }
        }

        HorizontalDivider()

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            // 1. Appearance
            item(key = "sec-appearance") {
                SettingsHeader(stringResource(R.string.settings_sec_appearance))
            }
            item(key = "appearance-card") {
                SettingsCard {
                    SettingChipGroup(
                        title = stringResource(R.string.settings_theme),
                        options = listOf(
                            AppearanceMode.SYSTEM to stringResource(R.string.settings_theme_system),
                            AppearanceMode.LIGHT to stringResource(R.string.settings_theme_light),
                            AppearanceMode.DARK to stringResource(R.string.settings_theme_dark),
                        ),
                        selected = preferences.appearanceMode,
                        onSelect = { mode -> onUpdatePreferences { it.copy(appearanceMode = mode) } },
                    )
                    SettingChipGroup(
                        title = stringResource(R.string.settings_palette),
                        options = listOf(
                            RoutePalette.AGENCY to stringResource(R.string.settings_palette_agency),
                            RoutePalette.DISTINCT to stringResource(R.string.settings_palette_distinct),
                            RoutePalette.QUIET to stringResource(R.string.settings_palette_quiet),
                        ),
                        selected = preferences.routePalette,
                        onSelect = { p -> onUpdatePreferences { it.copy(routePalette = p) } },
                    )
                    Column {
                        Text(
                            text = "${stringResource(R.string.settings_line_width)}: ${(preferences.routeLineWidth * 100).roundToInt()}%",
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Slider(
                            value = preferences.routeLineWidth.toFloat(),
                            onValueChange = { v -> onUpdatePreferences { it.copy(routeLineWidth = v.toDouble()) } },
                            valueRange = 0.6f..1.6f,
                        )
                    }
                    SettingChipGroup(
                        title = stringResource(R.string.settings_marker_size),
                        options = listOf(
                            MarkerSize.SMALL to stringResource(R.string.settings_size_small),
                            MarkerSize.MEDIUM to stringResource(R.string.settings_size_medium),
                            MarkerSize.LARGE to stringResource(R.string.settings_size_large),
                        ),
                        selected = preferences.markerSize,
                        onSelect = { s -> onUpdatePreferences { it.copy(markerSize = s) } },
                    )
                    SettingSwitchRow(
                        title = stringResource(R.string.settings_show_route_on_bus),
                        checked = preferences.showRouteNameOnBuses,
                        onCheckedChange = { c -> onUpdatePreferences { it.copy(showRouteNameOnBuses = c) } },
                    )
                }
            }

            // 2. Map
            item(key = "sec-map") {
                SettingsHeader(stringResource(R.string.settings_sec_map))
            }
            item(key = "map-card") {
                SettingsCard {
                    SettingChipGroup(
                        title = stringResource(R.string.settings_focus_style),
                        options = listOf(
                            FocusStyle.HIDE to stringResource(R.string.settings_focus_hide),
                            FocusStyle.DIM to stringResource(R.string.settings_focus_dim),
                        ),
                        selected = preferences.focusStyle,
                        onSelect = { f -> onUpdatePreferences { it.copy(focusStyle = f) } },
                    )
                    if (preferences.focusStyle == FocusStyle.DIM) {
                        Column {
                            Text(
                                text = "${stringResource(R.string.settings_focus_fade)}: ${(preferences.focusFade * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelLarge,
                            )
                            Slider(
                                value = preferences.focusFade.toFloat(),
                                onValueChange = { v -> onUpdatePreferences { it.copy(focusFade = v.toDouble()) } },
                                valueRange = 0.02f..0.30f,
                            )
                        }
                    }
                    SettingChipGroup(
                        title = stringResource(R.string.settings_bus_stops),
                        options = listOf(
                            StopVisibility.ZOOMED to stringResource(R.string.settings_stops_zoomed),
                            StopVisibility.ALWAYS to stringResource(R.string.settings_stops_always),
                            StopVisibility.HIDDEN to stringResource(R.string.settings_stops_hidden),
                        ),
                        selected = preferences.stopVisibility,
                        onSelect = { v -> onUpdatePreferences { it.copy(stopVisibility = v) } },
                    )
                    SettingSwitchRow(
                        title = stringResource(R.string.settings_show_stop_names),
                        checked = preferences.showStopNames,
                        onCheckedChange = { c -> onUpdatePreferences { it.copy(showStopNames = c) } },
                    )
                    SettingSwitchRow(
                        title = stringResource(R.string.settings_remember_map_pos),
                        checked = preferences.rememberMapPosition,
                        onCheckedChange = { c -> onUpdatePreferences { it.copy(rememberMapPosition = c) } },
                    )
                }
            }

            // 3. Live buses
            item(key = "sec-live") {
                SettingsHeader(stringResource(R.string.settings_sec_live))
            }
            item(key = "live-card") {
                SettingsCard {
                    SettingChipGroup(
                        title = stringResource(R.string.settings_refresh_rate),
                        options = listOf(
                            0 to stringResource(R.string.settings_refresh_auto),
                            30 to stringResource(R.string.settings_refresh_30s),
                            60 to stringResource(R.string.settings_refresh_60s),
                        ),
                        selected = preferences.updateInterval,
                        onSelect = { sec -> onUpdatePreferences { it.copy(updateInterval = sec) } },
                    )
                    SettingSwitchRow(
                        title = stringResource(R.string.settings_estimate_positions),
                        checked = preferences.estimateBusPositions,
                        onCheckedChange = { c -> onUpdatePreferences { it.copy(estimateBusPositions = c) } },
                    )
                    SettingSwitchRow(
                        title = stringResource(R.string.settings_smooth_movement),
                        checked = preferences.smoothBusMovement,
                        onCheckedChange = { c -> onUpdatePreferences { it.copy(smoothBusMovement = c) } },
                    )
                    SettingSwitchRow(
                        title = stringResource(R.string.settings_pause_background),
                        checked = preferences.pauseLiveInBackground,
                        onCheckedChange = { c -> onUpdatePreferences { it.copy(pauseLiveInBackground = c) } },
                    )
                    SettingSwitchRow(
                        title = stringResource(R.string.data_save_mobile_data),
                        checked = preferences.saveMobileData,
                        onCheckedChange = { c -> onUpdatePreferences { it.copy(saveMobileData = c) } },
                    )
                    SettingsActionRow(
                        title = stringResource(R.string.data_settings_title),
                        onClick = onOpenDataSettings,
                    )
                }
            }

            // 4. Times
            item(key = "sec-times") {
                SettingsHeader(stringResource(R.string.settings_sec_times))
            }
            item(key = "times-card") {
                SettingsCard {
                    SettingChipGroup(
                        title = stringResource(R.string.settings_clock),
                        options = listOf(
                            ClockFormat.SYSTEM to stringResource(R.string.settings_clock_system),
                            ClockFormat.TWELVE_HOUR to stringResource(R.string.settings_clock_12),
                            ClockFormat.TWENTY_FOUR_HOUR to stringResource(R.string.settings_clock_24),
                        ),
                        selected = preferences.clockFormat,
                        onSelect = { c -> onUpdatePreferences { it.copy(clockFormat = c) } },
                    )
                    SettingChipGroup(
                        title = stringResource(R.string.settings_arrivals),
                        options = listOf(
                            ArrivalStyle.COUNTDOWN to stringResource(R.string.settings_arrivals_minutes),
                            ArrivalStyle.CLOCK to stringResource(R.string.settings_arrivals_clock),
                        ),
                        selected = preferences.arrivalStyle,
                        onSelect = { a -> onUpdatePreferences { it.copy(arrivalStyle = a) } },
                    )
                    val delayMode = when {
                        !preferences.showDelayDetails -> 0
                        !preferences.showScheduledTimes -> 1
                        else -> 2
                    }
                    SettingChipGroup(
                        title = stringResource(R.string.settings_delay_detail),
                        options = listOf(
                            0 to stringResource(R.string.settings_delay_off),
                            1 to stringResource(R.string.settings_delay_minutes),
                            2 to stringResource(R.string.settings_delay_timetable),
                        ),
                        selected = delayMode,
                        onSelect = { mode ->
                            onUpdatePreferences {
                                when (mode) {
                                    0 -> it.copy(showDelayDetails = false, showScheduledTimes = false)
                                    1 -> it.copy(showDelayDetails = true, showScheduledTimes = false)
                                    else -> it.copy(showDelayDetails = true, showScheduledTimes = true)
                                }
                            }
                        },
                    )
                }
            }

            // 5. Behavior & Language
            item(key = "sec-behavior") {
                SettingsHeader(stringResource(R.string.settings_sec_behavior))
            }
            item(key = "behavior-card") {
                SettingsCard {
                    SettingSwitchRow(
                        title = stringResource(R.string.settings_haptics),
                        checked = preferences.hapticFeedback,
                        onCheckedChange = { c -> onUpdatePreferences { it.copy(hapticFeedback = c) } },
                    )
                    SettingChipGroup(
                        title = stringResource(R.string.settings_language),
                        options = listOf(
                            AppLanguage.SYSTEM to stringResource(R.string.settings_lang_system),
                            AppLanguage.ENGLISH to stringResource(R.string.settings_lang_en),
                            AppLanguage.JAPANESE to stringResource(R.string.settings_lang_ja),
                        ),
                        selected = preferences.language,
                        onSelect = onChangeLanguage,
                    )
                }
            }

            // 6. Notifications (Route Watch)
            item(key = "sec-notifications") {
                SettingsHeader(stringResource(R.string.settings_sec_notifications))
            }
            item(key = "notifications-card") {
                SettingsCard {
                    SettingSwitchRow(
                        title = stringResource(R.string.settings_watch_enabled),
                        subtitle = stringResource(R.string.settings_watch_desc),
                        checked = preferences.watchEnabled,
                        onCheckedChange = { enable ->
                            if (enable) {
                                onEnsureNotificationPermission {
                                    onUpdatePreferences { it.copy(watchEnabled = true) }
                                }
                            } else {
                                onUpdatePreferences { it.copy(watchEnabled = false) }
                            }
                        },
                    )
                    SettingsActionRow(
                        title = stringResource(R.string.settings_watched_routes, preferences.watchedRoutes.size),
                        onClick = { showWatchedRoutesDialog = true },
                    )
                    SettingSwitchRow(
                        title = stringResource(R.string.settings_watch_late),
                        checked = preferences.watchLate,
                        onCheckedChange = { c -> onUpdatePreferences { it.copy(watchLate = c) } },
                    )
                    SettingChipGroup(
                        title = stringResource(R.string.settings_watch_late_min),
                        options = listOf(3, 5, 10, 15).map { it to stringResource(R.string.duration_minutes_short, it) },
                        selected = preferences.watchLateMinutes,
                        onSelect = { m -> onUpdatePreferences { it.copy(watchLateMinutes = m) } },
                    )
                    SettingSwitchRow(
                        title = stringResource(R.string.settings_watch_early),
                        checked = preferences.watchEarly,
                        onCheckedChange = { c -> onUpdatePreferences { it.copy(watchEarly = c) } },
                    )
                    SettingChipGroup(
                        title = stringResource(R.string.settings_watch_early_min),
                        options = listOf(1, 2, 3, 5).map { it to stringResource(R.string.duration_minutes_short, it) },
                        selected = preferences.watchEarlyMinutes,
                        onSelect = { m -> onUpdatePreferences { it.copy(watchEarlyMinutes = m) } },
                    )
                    SettingSwitchRow(
                        title = stringResource(R.string.settings_watch_alerts),
                        checked = preferences.watchAlerts,
                        onCheckedChange = { c -> onUpdatePreferences { it.copy(watchAlerts = c) } },
                    )
                }
            }

            // 7. Trip Planner
            item(key = "sec-planner") {
                SettingsHeader(stringResource(R.string.settings_sec_planner))
            }
            item(key = "planner-card") {
                SettingsCard {
                    SettingChipGroup(
                        title = stringResource(R.string.settings_walk_speed),
                        options = listOf(
                            WalkSpeed.SLOW to stringResource(R.string.settings_walk_slow),
                            WalkSpeed.NORMAL to stringResource(R.string.settings_walk_normal),
                            WalkSpeed.FAST to stringResource(R.string.settings_walk_fast),
                        ),
                        selected = preferences.walkSpeed,
                        onSelect = { w -> onUpdatePreferences { it.copy(walkSpeed = w) } },
                    )
                    SettingChipGroup(
                        title = stringResource(R.string.settings_max_walk),
                        options = listOf(400, 800, 1_200, 2_000).map { it to TimeText.distance(it.toDouble()) },
                        selected = preferences.maxWalkMeters,
                        onSelect = { m -> onUpdatePreferences { it.copy(maxWalkMeters = m) } },
                    )
                    SettingChipGroup(
                        title = stringResource(R.string.settings_max_transfers),
                        options = (0..3).map { it to it.toString() },
                        selected = preferences.maxTransfers,
                        onSelect = { t -> onUpdatePreferences { it.copy(maxTransfers = t) } },
                    )
                    SettingChipGroup(
                        title = stringResource(R.string.settings_transfer_buffer),
                        options = listOf(60, 180, 300).map { it to stringResource(R.string.duration_minutes_short, it / 60) },
                        selected = preferences.transferSeconds,
                        onSelect = { s -> onUpdatePreferences { it.copy(transferSeconds = s) } },
                    )
                    SettingSwitchRow(
                        title = stringResource(R.string.settings_accessible_only),
                        checked = preferences.accessibleOnly,
                        onCheckedChange = { c -> onUpdatePreferences { it.copy(accessibleOnly = c) } },
                    )
                    SettingChipGroup(
                        title = stringResource(R.string.settings_reminder_lead),
                        options = listOf(2, 5, 10, 15).map { it to stringResource(R.string.duration_minutes_short, it) },
                        selected = preferences.reminderLeadMinutes,
                        onSelect = { m -> onUpdatePreferences { it.copy(reminderLeadMinutes = m) } },
                    )
                    SettingsActionRow(
                        title = "${stringResource(R.string.settings_saved_places)} (${preferences.savedPlaces.size})",
                        onClick = { showSavedPlacesDialog = true },
                    )
                }
            }

            // 8. Timetable
            item(key = "sec-timetable") {
                SettingsHeader(stringResource(R.string.settings_sec_timetable))
            }
            item(key = "timetable-card") {
                SettingsCard {
                    if (schedule != null) {
                        Text(
                            text = stringResource(
                                R.string.settings_timetable_info,
                                schedule.feedVersion.ifBlank { "1" },
                                schedule.feedStart?.value?.toString() ?: "—",
                                schedule.feedEnd?.value?.toString() ?: "—",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OutlinedButton(
                        onClick = onRefreshTimetable,
                        enabled = !isRefreshingTimetable,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(
                                if (isRefreshingTimetable) {
                                    R.string.settings_timetable_refreshing
                                } else {
                                    R.string.settings_timetable_refresh
                                },
                            ),
                        )
                    }
                }
            }

            // 9. About & Reset
            item(key = "sec-about") {
                SettingsHeader(stringResource(R.string.settings_sec_about))
            }
            item(key = "about-card") {
                SettingsCard {
                    SettingsActionRow(
                        title = stringResource(R.string.settings_licenses),
                        onClick = onOpenLicenses,
                    )
                    val appContext = androidx.compose.ui.platform.LocalContext.current
                    val versionName = remember(appContext) {
                        runCatching {
                            @Suppress("DEPRECATION")
                            appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName
                        }.getOrNull().orEmpty().ifBlank { "0.1.0" }
                    }
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                    ) {
                        Text(stringResource(R.string.settings_version), style = MaterialTheme.typography.bodyMedium)
                        Text(versionName, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    OutlinedButton(
                        onClick = { showResetConfirm = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.settings_reset),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }

    if (showWatchedRoutesDialog) {
        val orderedRoutes = overlay?.orderedRoutes.orEmpty()
        Dialog(onDismissRequest = { showWatchedRoutesDialog = false }) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                tonalElevation = 8.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = stringResource(R.string.settings_watched_routes, preferences.watchedRoutes.size),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
                        items(orderedRoutes, key = { it.id }) { route ->
                            val checked = route.id in preferences.watchedRoutes
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onUpdatePreferences { cur ->
                                            val next = if (route.id in cur.watchedRoutes) {
                                                cur.watchedRoutes - route.id
                                            } else {
                                                cur.watchedRoutes + route.id
                                            }
                                            cur.copy(watchedRoutes = next)
                                        }
                                    }
                                    .padding(vertical = 4.dp),
                            ) {
                                Checkbox(checked = checked, onCheckedChange = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                RouteBadge(
                                    routeId = route.id,
                                    overlay = overlay,
                                    palette = preferences.routePalette,
                                    isDark = isDark,
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = route.longName.ifBlank { route.shortName },
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.End,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                    ) {
                        TextButton(onClick = { showWatchedRoutesDialog = false }) {
                            Text(stringResource(R.string.action_done))
                        }
                    }
                }
            }
        }
    }

    if (showSavedPlacesDialog) {
        AlertDialog(
            onDismissRequest = { showSavedPlacesDialog = false },
            title = { Text(stringResource(R.string.settings_saved_places)) },
            text = {
                if (preferences.savedPlaces.isEmpty()) {
                    Text(stringResource(R.string.search_no_results))
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (place in preferences.savedPlaces) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(place.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    val kindLabel = when (place.kind) {
                                        PlaceKind.HOME -> stringResource(R.string.plan_picker_home)
                                        PlaceKind.WORK -> stringResource(R.string.plan_picker_work)
                                        PlaceKind.OTHER -> stringResource(R.string.place_kind_other)
                                    }
                                    Text(kindLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(onClick = { onRemoveSavedPlace(place.id) }) {
                                    Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.action_remove))
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSavedPlacesDialog = false }) {
                    Text(stringResource(R.string.action_done))
                }
            },
        )
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text(stringResource(R.string.settings_reset_confirm_title)) },
            text = { Text(stringResource(R.string.settings_reset_confirm_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetConfirm = false
                        onResetSettings()
                    },
                ) {
                    Text(stringResource(R.string.settings_reset), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun SettingsHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .padding(top = 4.dp)
            .semantics { heading() },
    )
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(14.dp),
        ) {
            content()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> SettingChipGroup(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(text = title, style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((value, label) in options) {
                FilterChip(
                    selected = selected == value,
                    onClick = { onSelect(value) },
                    label = { Text(label) },
                )
            }
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium)
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SettingsActionRow(
    title: String,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = Icons.Default.ChevronRight,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
        )
    }
}
