package dev.kosuke.routeline.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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

/**
 * Full-panel mobile data and live polling settings sub-screen hosted inside Settings.
 */
@OptIn(ExperimentalLayoutApi::class)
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DataSettingsBody(
    preferences: Preferences,
    dataUsage: DataUsage,
    onUpdatePreferences: ((Preferences) -> Preferences) -> Unit,
    onResetMeter: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        // "Bus positions: Always live" badge
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF16A34A).copy(alpha = 0.14f))
                .padding(12.dp),
        ) {
            Text(
                text = stringResource(R.string.data_positions_always_live),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF15803D),
            )
            Text(
                text = stringResource(R.string.data_positions_always_live_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 2.dp),
            )
        }

        // Save mobile data toggle
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.data_save_mobile_data),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = stringResource(R.string.data_save_mobile_data_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = preferences.saveMobileData,
                onCheckedChange = { checked ->
                    onUpdatePreferences { it.copy(saveMobileData = checked) }
                },
            )
        }

        // Timetable only on Wi-Fi toggle
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp),
        ) {
            Text(
                text = stringResource(R.string.data_timetable_wifi_only),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = preferences.timetableOnlyOnWiFi,
                onCheckedChange = { checked ->
                    onUpdatePreferences { it.copy(timetableOnlyOnWiFi = checked) }
                },
            )
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

        // Wi-Fi prediction refresh
        Text(
            text = stringResource(R.string.data_predictions_wifi),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(vertical = 4.dp),
        ) {
            for (choice in PredictionRefresh.entries) {
                FilterChip(
                    selected = preferences.predictionsOnWiFi == choice,
                    onClick = {
                        onUpdatePreferences { it.copy(predictionsOnWiFi = choice) }
                    },
                    label = { Text(text = localizedPredictionRefresh(choice)) },
                )
            }
        }

        // Mobile prediction refresh
        Text(
            text = stringResource(R.string.data_predictions_mobile),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 6.dp),
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(vertical = 4.dp),
        ) {
            for (choice in PredictionRefresh.entries) {
                FilterChip(
                    selected = preferences.predictionsOnMobile == choice,
                    onClick = {
                        onUpdatePreferences { it.copy(predictionsOnMobile = choice) }
                    },
                    label = { Text(text = localizedPredictionRefresh(choice)) },
                )
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

        // DataMeter breakdown
        Text(
            text = stringResource(R.string.data_meter_title),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
        )
        Spacer(modifier = Modifier.height(6.dp))

        val kinds = listOf(
            DataKind.POSITIONS to stringResource(R.string.data_kind_positions),
            DataKind.PREDICTIONS to stringResource(R.string.data_kind_predictions),
            DataKind.ALERTS to stringResource(R.string.data_kind_alerts),
            DataKind.TIMETABLE to stringResource(R.string.data_kind_timetable),
        )
        for ((kind, label) in kinds) {
            val wifiBytes = dataUsage.bytes(kind, metered = false)
            val mobileBytes = dataUsage.bytes(kind, metered = true)
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    text = "${stringResource(R.string.data_meter_wifi)}: ${TimeText.formatBytes(wifiBytes)} \u00B7 " +
                        "${stringResource(R.string.data_meter_mobile)}: ${TimeText.formatBytes(mobileBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = stringResource(R.string.data_meter_total, TimeText.formatBytes(dataUsage.totalBytes())),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
            )
            OutlinedButton(onClick = onResetMeter) {
                Text(text = stringResource(R.string.data_meter_reset))
            }
        }
    }
}
