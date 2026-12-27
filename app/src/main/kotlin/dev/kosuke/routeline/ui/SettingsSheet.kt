package dev.kosuke.routeline.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.pm.PackageInfoCompat
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.Schedule
import dev.kosuke.routeline.map.FocusStyle
import dev.kosuke.routeline.state.TimetableUpdateResult
import dev.kosuke.routeline.support.AppLanguage
import dev.kosuke.routeline.support.AppearanceMode
import dev.kosuke.routeline.support.ArrivalStyle
import dev.kosuke.routeline.support.ClockFormat
import dev.kosuke.routeline.support.MarkerSize
import dev.kosuke.routeline.support.Preferences
import dev.kosuke.routeline.support.RoutePalette
import dev.kosuke.routeline.support.StopVisibility

/** The screens Settings leads to. */
data class SettingsNavigation(
    val dataSettings: () -> Unit,
    val myBuses: () -> Unit,
    val timetables: () -> Unit,
    val tripOptions: () -> Unit,
    val savedPlaces: () -> Unit,
    val favoriteStops: () -> Unit,
    val about: () -> Unit,
)

/** Every setting, in the sections and order of the iOS app. */
@Composable
fun SettingsSheet(
    preferences: Preferences,
    schedule: Schedule?,
    isRefreshingTimetable: Boolean,
    updateResult: TimetableUpdateResult?,
    onUpdatePreferences: ((Preferences) -> Preferences) -> Unit,
    onChangeLanguage: (AppLanguage) -> Unit,
    onEnsureNotificationPermission: (onGranted: () -> Unit) -> Unit,
    onRefreshTimetable: () -> Unit,
    onResetSettings: () -> Unit,
    navigation: SettingsNavigation,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showResetConfirm by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize()) {
        SettingsPageBar(stringResource(R.string.settings_title), onClose)
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "appearance") { AppearanceSection(preferences, onUpdatePreferences) }
            item(key = "map") { MapSection(preferences, onUpdatePreferences) }
            item(key = "live") { LiveSection(preferences, onUpdatePreferences, navigation.dataSettings) }
            item(key = "times") { TimesSection(preferences, onUpdatePreferences) }
            item(key = "behavior") { BehaviorSection(preferences, onUpdatePreferences, onChangeLanguage) }

            item(key = "notifications") {
                SettingsSection(stringResource(R.string.settings_sec_notifications)) {
                    DetailSwitchRow(
                        title = stringResource(R.string.settings_notify_buses),
                        detailLabel = stringResource(R.string.settings_notification_settings),
                        checked = preferences.watchEnabled,
                        onOpenDetail = navigation.myBuses,
                        onCheckedChange = { on ->
                            if (on) {
                                onEnsureNotificationPermission { onUpdatePreferences { it.copy(watchEnabled = true) } }
                            } else {
                                onUpdatePreferences { it.copy(watchEnabled = false) }
                            }
                        },
                    )
                }
            }

            item(key = "planner") {
                SettingsSection(stringResource(R.string.settings_sec_planner)) {
                    SettingLinkRow(stringResource(R.string.settings_trip_options), onClick = navigation.tripOptions)
                    SettingLinkRow(stringResource(R.string.settings_saved_places), onClick = navigation.savedPlaces)
                }
            }

            item(key = "favorites") {
                SettingsSection(stringResource(R.string.settings_sec_favorites)) {
                    SettingLinkRow(stringResource(R.string.settings_favorite_stops), onClick = navigation.favoriteStops)
                    SettingValueRow(
                        stringResource(R.string.settings_favorite_routes),
                        preferences.favoriteRoutes.size.toString(),
                    )
                }
            }

            item(key = "data") {
                DataSection(schedule, isRefreshingTimetable, updateResult, onRefreshTimetable, navigation.timetables)
            }

            item(key = "about") {
                SettingsSection(null) {
                    SettingLinkRow(stringResource(R.string.about_title), onClick = navigation.about)
                    SettingValueRow(stringResource(R.string.settings_version), appVersion())
                    TextButton(onClick = { showResetConfirm = true }) {
                        Text(stringResource(R.string.settings_reset), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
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
                TextButton(onClick = { showResetConfirm = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

@Composable
private fun AppearanceSection(preferences: Preferences, update: ((Preferences) -> Preferences) -> Unit) {
    SettingsSection(stringResource(R.string.settings_sec_appearance)) {
        SettingPickerRow(
            title = stringResource(R.string.settings_theme),
            options = listOf(
                AppearanceMode.SYSTEM to stringResource(R.string.settings_theme_system),
                AppearanceMode.LIGHT to stringResource(R.string.settings_theme_light),
                AppearanceMode.DARK to stringResource(R.string.settings_theme_dark),
            ),
            selected = preferences.appearanceMode,
            onSelect = { mode -> update { it.copy(appearanceMode = mode) } },
        )
        SettingPickerRow(
            title = stringResource(R.string.settings_palette),
            options = listOf(
                RoutePalette.AGENCY to stringResource(R.string.settings_palette_agency),
                RoutePalette.DISTINCT to stringResource(R.string.settings_palette_distinct),
                RoutePalette.QUIET to stringResource(R.string.settings_palette_quiet),
            ),
            selected = preferences.routePalette,
            onSelect = { palette -> update { it.copy(routePalette = palette) } },
        )
        SliderRow(
            title = stringResource(R.string.settings_line_width),
            value = preferences.routeLineWidth,
            range = 0.6f..1.6f,
            steps = 9,
            onChange = { width -> update { it.copy(routeLineWidth = width) } },
        )
        SettingPickerRow(
            title = stringResource(R.string.settings_marker_size),
            options = listOf(
                MarkerSize.SMALL to stringResource(R.string.settings_size_small),
                MarkerSize.MEDIUM to stringResource(R.string.settings_size_medium),
                MarkerSize.LARGE to stringResource(R.string.settings_size_large),
            ),
            selected = preferences.markerSize,
            onSelect = { size -> update { it.copy(markerSize = size) } },
        )
        SettingSwitchRow(
            title = stringResource(R.string.settings_show_route_on_bus),
            checked = preferences.showRouteNameOnBuses,
            onCheckedChange = { on -> update { it.copy(showRouteNameOnBuses = on) } },
        )
    }
}

@Composable
private fun MapSection(preferences: Preferences, update: ((Preferences) -> Preferences) -> Unit) {
    SettingsSection(stringResource(R.string.settings_sec_map)) {
        SettingPickerRow(
            title = stringResource(R.string.settings_focus_style),
            options = listOf(
                FocusStyle.HIDE to stringResource(R.string.settings_focus_hide),
                FocusStyle.DIM to stringResource(R.string.settings_focus_dim),
            ),
            selected = preferences.focusStyle,
            onSelect = { style -> update { it.copy(focusStyle = style) } },
        )
        if (preferences.focusStyle == FocusStyle.DIM) {
            SliderRow(
                title = stringResource(R.string.settings_focus_fade),
                value = preferences.focusFade,
                range = 0.02f..0.30f,
                steps = 13,
                onChange = { fade -> update { it.copy(focusFade = fade) } },
                lowLabel = stringResource(R.string.settings_fainter),
                highLabel = stringResource(R.string.settings_clearer),
            )
        }
        SettingPickerRow(
            title = stringResource(R.string.settings_bus_stops),
            options = listOf(
                StopVisibility.ZOOMED to stringResource(R.string.settings_stops_zoomed),
                StopVisibility.ALWAYS to stringResource(R.string.settings_stops_always),
                StopVisibility.HIDDEN to stringResource(R.string.settings_stops_hidden),
            ),
            selected = preferences.stopVisibility,
            onSelect = { visibility -> update { it.copy(stopVisibility = visibility) } },
        )
        SettingSwitchRow(
            title = stringResource(R.string.settings_show_stop_names),
            checked = preferences.showStopNames,
            onCheckedChange = { on -> update { it.copy(showStopNames = on) } },
        )
        SettingSwitchRow(
            title = stringResource(R.string.settings_remember_map_pos),
            checked = preferences.rememberMapPosition,
            onCheckedChange = { on -> update { it.copy(rememberMapPosition = on) } },
        )
        SettingValueRow(stringResource(R.string.settings_map_data), stringResource(R.string.settings_map_data_value))
    }
}

@Composable
private fun LiveSection(preferences: Preferences, update: ((Preferences) -> Preferences) -> Unit, onOpenData: () -> Unit) {
    SettingsSection(stringResource(R.string.settings_sec_live)) {
        SettingPickerRow(
            title = stringResource(R.string.settings_refresh_rate),
            options = listOf(
                0 to stringResource(R.string.settings_refresh_auto),
                30 to stringResource(R.string.settings_refresh_30s),
                60 to stringResource(R.string.settings_refresh_60s),
            ),
            selected = preferences.updateInterval,
            onSelect = { seconds -> update { it.copy(updateInterval = seconds) } },
        )
        SettingSwitchRow(
            title = stringResource(R.string.settings_estimate_positions),
            checked = preferences.estimateBusPositions,
            onCheckedChange = { on -> update { it.copy(estimateBusPositions = on) } },
        )
        SettingSwitchRow(
            title = stringResource(R.string.settings_smooth_movement),
            checked = preferences.smoothBusMovement,
            onCheckedChange = { on -> update { it.copy(smoothBusMovement = on) } },
        )
        SettingSwitchRow(
            title = stringResource(R.string.settings_pause_background),
            checked = preferences.pauseLiveInBackground,
            onCheckedChange = { on -> update { it.copy(pauseLiveInBackground = on) } },
        )
        DetailSwitchRow(
            title = stringResource(R.string.data_save_mobile_data),
            detailLabel = stringResource(R.string.data_settings_title),
            checked = preferences.saveMobileData,
            onOpenDetail = onOpenData,
            onCheckedChange = { on -> update { it.copy(saveMobileData = on) } },
        )
    }
}

@Composable
private fun TimesSection(preferences: Preferences, update: ((Preferences) -> Preferences) -> Unit) {
    SettingsSection(stringResource(R.string.settings_sec_times)) {
        SettingPickerRow(
            title = stringResource(R.string.settings_clock),
            options = listOf(
                ClockFormat.SYSTEM to stringResource(R.string.settings_clock_system),
                ClockFormat.TWELVE_HOUR to stringResource(R.string.settings_clock_12),
                ClockFormat.TWENTY_FOUR_HOUR to stringResource(R.string.settings_clock_24),
            ),
            selected = preferences.clockFormat,
            onSelect = { format -> update { it.copy(clockFormat = format) } },
        )
        SettingPickerRow(
            title = stringResource(R.string.settings_arrivals),
            options = listOf(
                ArrivalStyle.COUNTDOWN to stringResource(R.string.settings_arrivals_minutes),
                ArrivalStyle.CLOCK to stringResource(R.string.settings_arrivals_clock),
            ),
            selected = preferences.arrivalStyle,
            onSelect = { style -> update { it.copy(arrivalStyle = style) } },
        )
        // The two stored switches as one choice: off, minutes, or minutes with the timetable's time.
        val detail = when {
            !preferences.showDelayDetails -> 0
            !preferences.showScheduledTimes -> 1
            else -> 2
        }
        SettingPickerRow(
            title = stringResource(R.string.settings_delay_detail),
            options = listOf(
                0 to stringResource(R.string.settings_delay_off),
                1 to stringResource(R.string.settings_delay_minutes),
                2 to stringResource(R.string.settings_delay_timetable),
            ),
            selected = detail,
            onSelect = { choice ->
                update { it.copy(showDelayDetails = choice != 0, showScheduledTimes = choice == 2) }
            },
        )
    }
}

@Composable
private fun BehaviorSection(
    preferences: Preferences,
    update: ((Preferences) -> Preferences) -> Unit,
    onChangeLanguage: (AppLanguage) -> Unit,
) {
    val context = LocalContext.current
    SettingsSection(stringResource(R.string.settings_sec_behavior)) {
        SettingSwitchRow(
            title = stringResource(R.string.settings_haptics),
            checked = preferences.hapticFeedback,
            onCheckedChange = { on -> update { it.copy(hapticFeedback = on) } },
        )
        SettingPickerRow(
            title = stringResource(R.string.settings_language),
            options = listOf(
                AppLanguage.SYSTEM to stringResource(R.string.settings_lang_system),
                AppLanguage.ENGLISH to stringResource(R.string.settings_lang_en),
                AppLanguage.JAPANESE to stringResource(R.string.settings_lang_ja),
            ),
            selected = preferences.language,
            onSelect = onChangeLanguage,
        )
        // The system's page for this app, where the location permission and the system's language for it are.
        SettingLinkRow(stringResource(R.string.settings_system_page)) {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}

@Composable
private fun DataSection(
    schedule: Schedule?,
    isRefreshing: Boolean,
    updateResult: TimetableUpdateResult?,
    onRefresh: () -> Unit,
    onOpenTimetables: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SettingsSection(stringResource(R.string.settings_sec_data)) {
            if (schedule != null) {
                SettingValueRow(stringResource(R.string.settings_timetable_version), schedule.feedVersion)
                formatServiceDateRange(null, schedule.feedEnd)?.let {
                    SettingValueRow(stringResource(R.string.settings_valid_until), it)
                }
            }
            SettingLinkRow(stringResource(R.string.timetables_title), onClick = onOpenTimetables)
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onRefresh, enabled = !isRefreshing) {
                    Text(stringResource(R.string.settings_refresh_timetable))
                }
                if (isRefreshing) {
                    Spacer(Modifier.width(8.dp))
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                }
            }
            if (updateResult != null) SheetNote(stringResource(updateResult.message()))
        }
        // The city and OpenStreetMap require these credits.
        Text(
            text = stringResource(R.string.settings_data_credit),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

/** A switch with a button beside its label that opens the details of what it switches. */
@Composable
private fun DetailSwitchRow(
    title: String,
    detailLabel: String,
    checked: Boolean,
    onOpenDetail: () -> Unit,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f, fill = false))
        IconButton(onClick = onOpenDetail) {
            Icon(Icons.Default.Tune, contentDescription = detailLabel, tint = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.semantics { contentDescription = title },
        )
    }
}

@Composable
private fun SliderRow(
    title: String,
    value: Double,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onChange: (Double) -> Unit,
    lowLabel: String? = null,
    highLabel: String? = null,
) {
    var position by remember(value) { mutableFloatStateOf(value.toFloat()) }
    Column(modifier = Modifier.padding(vertical = 4.dp)) {
        Text(title, style = MaterialTheme.typography.bodyMedium)
        Slider(
            value = position,
            onValueChange = { position = it },
            // Stored to two places, as the iOS app stores its steps.
            onValueChangeFinished = { onChange(Math.round(position * 100) / 100.0) },
            valueRange = range,
            steps = steps,
            modifier = Modifier.semantics { contentDescription = title },
        )
        if (lowLabel != null && highLabel != null) {
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(lowLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                Text(highLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** "1.2.0 (7)", as the iOS app writes its version and build. */
@Composable
private fun appVersion(): String {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            @Suppress("DEPRECATION")
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            "${info.versionName.orEmpty()} (${PackageInfoCompat.getLongVersionCode(info)})"
        }.getOrDefault("")
    }
}
