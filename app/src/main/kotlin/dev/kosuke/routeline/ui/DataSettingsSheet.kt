package dev.kosuke.routeline.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.DataKind
import dev.kosuke.routeline.core.DataUsage
import dev.kosuke.routeline.core.PredictionRefresh
import dev.kosuke.routeline.support.Preferences
import dev.kosuke.routeline.support.TimeText
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * Full-panel mobile data and live polling settings sub-screen hosted inside Settings.
 */
@Composable
fun DataSettingsScreen(
    preferences: Preferences,
    dataUsage: DataUsage,
    onUpdatePreferences: ((Preferences) -> Preferences) -> Unit,
    onResetMeter: () -> Unit,
    onBack: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.action_back),
                )
            }
            Text(
                text = stringResource(R.string.data_settings_title),
                style = MaterialTheme.typography.titleMedium,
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

        HorizontalDivider()

        DataSettingsBody(
            preferences = preferences,
            dataUsage = dataUsage,
            onUpdatePreferences = onUpdatePreferences,
            onResetMeter = onResetMeter,
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        )
    }
}

/**
 * Standalone dialog wrapper for mobile data and polling settings.
 */
@Composable
fun DataSettingsSheet(
    preferences: Preferences,
    dataUsage: DataUsage,
    onUpdatePreferences: ((Preferences) -> Preferences) -> Unit,
    onResetMeter: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.data_settings_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.action_close),
                        )
                    }
                }

                DataSettingsBody(
                    preferences = preferences,
                    dataUsage = dataUsage,
                    onUpdatePreferences = onUpdatePreferences,
                    onResetMeter = onResetMeter,
                )
            }
        }
    }
}

@Composable
private fun DataSettingsBody(
    preferences: Preferences,
    dataUsage: DataUsage,
    onUpdatePreferences: ((Preferences) -> Preferences) -> Unit,
    onResetMeter: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirmReset by remember { mutableStateOf(false) }
    val locale = LocalConfiguration.current.locales[0]
    val since = remember(dataUsage.since, locale) {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
            .withLocale(locale)
            .withZone(ZoneId.systemDefault())
            .format(dataUsage.since)
    }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp), modifier = modifier) {
        SettingsSection(null) {
            SettingSwitchRow(stringResource(R.string.data_save_mobile_data), preferences.saveMobileData) { on ->
                onUpdatePreferences { it.copy(saveMobileData = on) }
            }
        }

        SettingsSection(stringResource(R.string.data_kind_positions)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics(mergeDescendants = true) {},
            ) {
                Icon(Icons.Default.Sensors, contentDescription = null, tint = StatusColors.onTime)
                Text(stringResource(R.string.data_always_live), color = StatusColors.onTime)
            }
        }

        SettingsSection(stringResource(R.string.data_kind_predictions)) {
            val options = PredictionRefresh.entries.map { it to localizedPredictionRefresh(it) }
            SettingPickerRow(stringResource(R.string.data_on_wifi), options, preferences.predictionsOnWiFi) { choice ->
                onUpdatePreferences { it.copy(predictionsOnWiFi = choice) }
            }
            SettingPickerRow(stringResource(R.string.data_on_mobile), options, preferences.predictionsOnMobile) { choice ->
                onUpdatePreferences { it.copy(predictionsOnMobile = choice) }
            }
        }

        SettingsSection(stringResource(R.string.data_kind_timetable)) {
            SettingSwitchRow(stringResource(R.string.data_timetable_wifi_only), preferences.timetableOnlyOnWiFi) { on ->
                onUpdatePreferences { it.copy(timetableOnlyOnWiFi = on) }
            }
        }

        SettingsSection(stringResource(R.string.data_meter_since, since)) {
            val kinds = listOf(
                DataKind.POSITIONS to R.string.data_kind_positions,
                DataKind.PREDICTIONS to R.string.data_kind_predictions,
                DataKind.ALERTS to R.string.data_kind_alerts,
                DataKind.TIMETABLE to R.string.data_kind_timetable,
            )
            for ((kind, label) in kinds) {
                UsageRow(
                    stringResource(label),
                    wifi = dataUsage.bytes(kind, metered = false),
                    mobile = dataUsage.bytes(kind, metered = true),
                )
            }
            UsageRow(
                stringResource(R.string.data_meter_total),
                wifi = dataUsage.bytes(metered = false),
                mobile = dataUsage.bytes(metered = true),
                bold = true,
            )
            TextButton(onClick = { confirmReset = true }) {
                Text(stringResource(R.string.data_meter_reset), color = MaterialTheme.colorScheme.error)
            }
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text(stringResource(R.string.data_meter_reset_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmReset = false
                        onResetMeter()
                    },
                ) {
                    Text(stringResource(R.string.data_meter_reset_action), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

/** What one kind of data has cost, with how much of it went over mobile data. */
@Composable
private fun UsageRow(title: String, wifi: Long, mobile: Long, bold: Boolean = false) {
    val weight = if (bold) FontWeight.SemiBold else FontWeight.Normal
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics(mergeDescendants = true) {}) {
        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = weight, modifier = Modifier.weight(1f))
            Text(TimeText.formatBytes(wifi + mobile), style = MaterialTheme.typography.bodyMedium, fontWeight = weight)
        }
        Text(
            text = stringResource(R.string.data_meter_split, TimeText.formatBytes(wifi), TimeText.formatBytes(mobile)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
