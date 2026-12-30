package dev.kosuke.routeline.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.Compass
import dev.kosuke.routeline.core.WatchRule
import dev.kosuke.routeline.map.MapOverlay
import dev.kosuke.routeline.map.MapOverlayData
import dev.kosuke.routeline.support.Preferences
import dev.kosuke.routeline.support.TimeText
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.UUID

/**
 * Notifications settings sub-screen featuring the master toggle, "My buses" commute rules list
 * with stop/route/day/hour editor, and late/early/alert notification thresholds.
 */
@Composable
fun MyBusesScreen(
    preferences: Preferences,
    overlay: MapOverlay?,
    timeText: TimeText,
    isDark: Boolean,
    onUpdatePreferences: ((Preferences) -> Preferences) -> Unit,
    onEnsureNotificationPermission: (onGranted: () -> Unit) -> Unit,
    isDropOffOnly: (String) -> Boolean,
    onSaveRule: (WatchRule) -> Unit,
    onDeleteRule: (String) -> Unit,
    onToggleRule: (String) -> Unit,
    onBack: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var notificationsEnabled by remember { mutableStateOf(true) }
    // Checked again on every return, because the rider may have just changed it in system settings.
    LifecycleResumeEffect(Unit) {
        notificationsEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
        onPauseOrDispose {}
    }
    var editingRule by remember { mutableStateOf<WatchRule?>(null) }
    var isNewRule by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.action_back),
                )
            }
            Text(
                text = stringResource(R.string.settings_sec_notifications),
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
            item(key = "watch-master") {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    tonalElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(14.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .toggleable(value = preferences.watchEnabled, role = Role.Switch) { enable ->
                                    if (enable) {
                                        onEnsureNotificationPermission {
                                            onUpdatePreferences { it.copy(watchEnabled = true) }
                                        }
                                    } else {
                                        onUpdatePreferences { it.copy(watchEnabled = false) }
                                    }
                                },
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.my_buses_notify_title),
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    text = stringResource(R.string.my_buses_notify_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Switch(checked = preferences.watchEnabled, onCheckedChange = null)
                        }
                        if (preferences.watchEnabled && !notificationsEnabled) {
                            Text(
                                text = stringResource(R.string.notifications_off_warning),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                            TextButton(onClick = { openNotificationSettings(context) }) {
                                Text(stringResource(R.string.location_denied_settings))
                            }
                        }
                    }
                }
            }

            if (!preferences.watchEnabled) return@LazyColumn

            item(key = "sec-my-buses") {
                Text(
                    text = stringResource(R.string.my_buses_section_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .semantics { heading() },
                )
            }

            if (preferences.watchRules.isEmpty()) {
                item(key = "my-buses-empty") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        tonalElevation = 1.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.my_buses_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }
            } else {
                items(preferences.watchRules, key = { it.id }) { rule ->
                    MyBusRuleCard(
                        rule = rule,
                        overlay = overlay,
                        preferences = preferences,
                        timeText = timeText,
                        isDark = isDark,
                        onEdit = {
                            isNewRule = false
                            editingRule = rule
                        },
                        onToggle = { onToggleRule(rule.id) },
                    )
                }
            }

            item(key = "add-bus-btn") {
                OutlinedButton(
                    onClick = {
                        isNewRule = true
                        editingRule = WatchRule(id = UUID.randomUUID().toString(), stopId = "")
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.my_buses_add))
                }
            }

            item(key = "sec-tell-me") {
                Text(
                    text = stringResource(R.string.my_buses_tell_me_when),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .semantics { heading() },
                )
            }

            item(key = "thresholds-card") {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    tonalElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(14.dp),
                    ) {
                        SettingSwitchRow(stringResource(R.string.settings_watch_late), preferences.watchLate) { on ->
                            onUpdatePreferences { it.copy(watchLate = on) }
                        }
                        if (preferences.watchLate) {
                            WatchMinutesChips(
                                label = stringResource(R.string.settings_watch_late_min),
                                options = listOf(3, 5, 10, 15),
                                selected = preferences.watchLateMinutes,
                                onSelect = { m -> onUpdatePreferences { it.copy(watchLateMinutes = m) } },
                            )
                        }
                        SettingSwitchRow(stringResource(R.string.settings_watch_early), preferences.watchEarly) { on ->
                            onUpdatePreferences { it.copy(watchEarly = on) }
                        }
                        if (preferences.watchEarly) {
                            WatchMinutesChips(
                                label = stringResource(R.string.settings_watch_early_min),
                                options = listOf(1, 2, 3, 5),
                                selected = preferences.watchEarlyMinutes,
                                onSelect = { m -> onUpdatePreferences { it.copy(watchEarlyMinutes = m) } },
                            )
                        }
                        SettingSwitchRow(stringResource(R.string.settings_watch_alerts), preferences.watchAlerts) { on ->
                            onUpdatePreferences { it.copy(watchAlerts = on) }
                        }
                        Text(
                            text = stringResource(R.string.my_buses_cancelled_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    val ruleToEdit = editingRule
    if (ruleToEdit != null) {
        WatchRuleEditorDialog(
            initialRule = ruleToEdit,
            isNew = isNewRule,
            overlay = overlay,
            preferences = preferences,
            timeText = timeText,
            isDark = isDark,
            isDropOffOnly = isDropOffOnly,
            onSave = { updated ->
                onSaveRule(updated)
                editingRule = null
            },
            onDelete = {
                onDeleteRule(ruleToEdit.id)
                editingRule = null
            },
            onDismiss = { editingRule = null },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MyBusRuleCard(
    rule: WatchRule,
    overlay: MapOverlay?,
    preferences: Preferences,
    timeText: TimeText,
    isDark: Boolean,
    onEdit: () -> Unit,
    onToggle: () -> Unit,
) {
    val stop = overlay?.stops?.get(rule.stopId)
    val stopTitle = stop?.name ?: stringResource(R.string.my_buses_missing_stop)
    val routes = rule.routeIds.ifEmpty { routesAt(overlay, rule.stopId).map { it.id } }
    val daysSummary = formatRuleDays(rule.days)
    val hoursSummary = "${formatMinuteOfDay(rule.startMinute, timeText)} \u2013 ${formatMinuteOfDay(rule.endMinute, timeText)}"

    Surface(
        shape = RoundedCornerShape(14.dp),
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onEdit),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(14.dp),
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = stopTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                StopSide(stop, showsCode = false)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    for (routeId in routes.take(MAX_ROUTE_BADGES)) {
                        RouteBadge(routeId = routeId, overlay = overlay, palette = preferences.routePalette, compact = true)
                    }
                    if (routes.size > MAX_ROUTE_BADGES) {
                        Text(
                            text = "+${routes.size - MAX_ROUTE_BADGES}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Text(
                    text = "$daysSummary \u00B7 $hoursSummary",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Switch(
                checked = rule.enabled,
                onCheckedChange = { onToggle() },
                modifier = Modifier.semantics { contentDescription = stopTitle },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun WatchRuleEditorDialog(
    initialRule: WatchRule,
    isNew: Boolean,
    overlay: MapOverlay?,
    preferences: Preferences,
    timeText: TimeText,
    isDark: Boolean,
    isDropOffOnly: (String) -> Boolean,
    onSave: (WatchRule) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val selectedLabel = stringResource(R.string.state_selected)
    val notSelectedLabel = stringResource(R.string.state_not_selected)
    var stopId by remember(initialRule.id) { mutableStateOf(initialRule.stopId) }
    var selectedRoutes by remember(initialRule.id) { mutableStateOf(initialRule.routeIds.toSet()) }
    var selectedDays by remember(initialRule.id) { mutableStateOf(initialRule.days.toSet()) }
    var startMinute by remember(initialRule.id) { mutableIntStateOf(initialRule.startMinute) }
    var endMinute by remember(initialRule.id) { mutableIntStateOf(initialRule.endMinute) }
    var showStopPicker by remember { mutableStateOf(false) }
    var pickingStartTime by remember { mutableStateOf(false) }
    var pickingEndTime by remember { mutableStateOf(false) }

    val selectedStop = overlay?.stops?.get(stopId)
    val routesAtStop = remember(stopId, overlay) { routesAt(overlay, stopId) }

    val locale = LocalConfiguration.current.locales[0]
    val dayLabels = listOf(
        stringResource(R.string.weekday_mon_short),
        stringResource(R.string.weekday_tue_short),
        stringResource(R.string.weekday_wed_short),
        stringResource(R.string.weekday_thu_short),
        stringResource(R.string.weekday_fri_short),
        stringResource(R.string.weekday_sat_short),
        stringResource(R.string.weekday_sun_short),
    )

    // A watch waits for a bus to get on, so it needs a stop where one picks riders up.
    val noBoarding = isDropOffOnly(stopId)
    val canSave = stopId.isNotBlank() && !noBoarding && selectedDays.isNotEmpty() && startMinute < endMinute

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            tonalElevation = 8.dp,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 640.dp),
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = stringResource(if (isNew) R.string.my_buses_add else R.string.my_buses_edit),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(modifier = Modifier.height(12.dp))

                Column(
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                ) {
                    // Stop selector
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(R.string.my_buses_stop_label),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            tonalElevation = 2.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { showStopPicker = true },
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(12.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = selectedStop?.name ?: stringResource(R.string.my_buses_pick_stop),
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    StopSide(selectedStop, showsCode = true)
                                }
                                Icon(Icons.Default.ChevronRight, contentDescription = null)
                            }
                        }
                        if (noBoarding) {
                            Text(
                                text = stringResource(R.string.my_buses_no_boarding),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }

                    // Routes at stop
                    if (stopId.isNotEmpty()) {
                        Column {
                            Text(
                                text = stringResource(R.string.my_buses_routes_label),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            for (route in routesAtStop) {
                                val chosen = route.id in selectedRoutes
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .toggleable(value = chosen, role = Role.Checkbox) { on ->
                                            val next = if (on) selectedRoutes + route.id else selectedRoutes - route.id
                                            // All of them is the same as none chosen.
                                            selectedRoutes = if (next.containsAll(routesAtStop.map { it.id })) emptySet() else next
                                        },
                                ) {
                                    RouteBadge(routeId = route.id, overlay = overlay, palette = preferences.routePalette)
                                    Text(
                                        text = route.longName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Icon(
                                        imageVector = if (chosen) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                                        contentDescription = null,
                                        tint = if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                    )
                                }
                            }
                            Text(
                                text = stringResource(R.string.my_buses_routes_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    // Days of week
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(R.string.my_buses_days_label),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            for (dayIdx in 0..6) {
                                val active = dayIdx in selectedDays
                                val fullDayName = remember(dayIdx, locale) {
                                    DayOfWeek.of(dayIdx + 1).getDisplayName(TextStyle.FULL, locale)
                                }
                                Surface(
                                    shape = CircleShape,
                                    color = if (active) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    },
                                    border = if (active) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .semantics {
                                            contentDescription = fullDayName
                                            stateDescription = if (active) selectedLabel else notSelectedLabel
                                        }
                                        .clickable(role = Role.Checkbox) {
                                            selectedDays = if (active) {
                                                selectedDays - dayIdx
                                            } else {
                                                selectedDays + dayIdx
                                            }
                                        },
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = dayLabels[dayIdx],
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = if (active) {
                                                MaterialTheme.colorScheme.onPrimary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Hours
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(R.string.my_buses_hours_label),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(onClick = { pickingStartTime = true }) {
                                Text("${stringResource(R.string.my_buses_from)}: ${formatMinuteOfDay(startMinute, timeText)}")
                            }
                            OutlinedButton(onClick = { pickingEndTime = true }) {
                                Text("${stringResource(R.string.my_buses_to)}: ${formatMinuteOfDay(endMinute, timeText)}")
                            }
                        }
                        if (startMinute >= endMinute) {
                            Text(
                                text = stringResource(R.string.my_buses_hours_invalid),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }

                    if (!isNew) {
                        OutlinedButton(
                            onClick = onDelete,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.my_buses_delete),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.action_cancel))
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        enabled = canSave,
                        onClick = {
                            onSave(
                                initialRule.copy(
                                    stopId = stopId,
                                    routeIds = selectedRoutes.sorted(),
                                    days = selectedDays.sorted(),
                                    startMinute = startMinute,
                                    endMinute = endMinute,
                                ),
                            )
                        },
                    ) {
                        Text(stringResource(R.string.action_save))
                    }
                }
            }
        }
    }

    if (showStopPicker) {
        WatchStopPickerDialog(
            overlay = overlay,
            preferences = preferences,
            isDark = isDark,
            onSelectStop = { chosenStopId ->
                if (chosenStopId != stopId) {
                    stopId = chosenStopId
                    val validRoutes = overlay?.network?.routesByStop?.get(chosenStopId).orEmpty().toSet()
                    selectedRoutes = selectedRoutes.filter { it in validRoutes }.toSet()
                }
                showStopPicker = false
            },
            onDismiss = { showStopPicker = false },
        )
    }

    if (pickingStartTime) {
        val state = rememberTimePickerState(
            initialHour = (startMinute / 60).coerceIn(0, 23),
            initialMinute = (startMinute % 60).coerceIn(0, 59),
            is24Hour = timeText.use24Hour,
        )
        AlertDialog(
            onDismissRequest = { pickingStartTime = false },
            title = { Text(stringResource(R.string.my_buses_from)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    TimePicker(state = state)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        startMinute = state.hour * 60 + state.minute
                        if (endMinute <= startMinute) {
                            endMinute = (startMinute + 60).coerceAtMost(23 * 60 + 59)
                        }
                        pickingStartTime = false
                    },
                ) {
                    Text(stringResource(R.string.action_done))
                }
            },
            dismissButton = {
                TextButton(onClick = { pickingStartTime = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (pickingEndTime) {
        val state = rememberTimePickerState(
            initialHour = (endMinute / 60).coerceIn(0, 23),
            initialMinute = (endMinute % 60).coerceIn(0, 59),
            is24Hour = timeText.use24Hour,
        )
        AlertDialog(
            onDismissRequest = { pickingEndTime = false },
            title = { Text(stringResource(R.string.my_buses_to)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    TimePicker(state = state)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        endMinute = state.hour * 60 + state.minute
                        pickingEndTime = false
                    },
                ) {
                    Text(stringResource(R.string.action_done))
                }
            },
            dismissButton = {
                TextButton(onClick = { pickingEndTime = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WatchStopPickerDialog(
    overlay: MapOverlay?,
    preferences: Preferences,
    isDark: Boolean,
    onSelectStop: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val allStops = overlay?.data?.stops.orEmpty()
    val filteredStops = remember(query, allStops, preferences.favoriteStops, preferences.recentStops) {
        val q = query.trim()
        if (q.isEmpty()) {
            (preferences.favoriteStops + preferences.recentStops).distinct()
                .mapNotNull { overlay?.stops?.get(it) }
                .take(8)
        } else {
            allStops.filter { s ->
                s.name.contains(q, ignoreCase = true) || s.code.startsWith(q, ignoreCase = true)
            }.sortedWith(compareBy({ it.name }, { it.code })).take(20)
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            tonalElevation = 8.dp,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp),
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = stringResource(R.string.my_buses_pick_stop),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(stringResource(R.string.search_hint)) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(8.dp))
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f, fill = false),
                ) {
                    items(filteredStops, key = { it.id }) { stop ->
                        val side = stop.facing?.let { Compass.direction(it)?.boundLabel }
                            ?.let { localizedDirectionName(it) }
                        val routes = routesAt(overlay, stop.id).map { it.id }.take(4)
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            tonalElevation = 1.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onSelectStop(stop.id) },
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(10.dp),
                            ) {
                                Text(
                                    text = stop.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (side != null) {
                                        Text(
                                            text = side,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    if (stop.code.isNotBlank()) {
                                        Text(
                                            text = "#${stop.code}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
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
                                                palette = preferences.routePalette,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WatchMinutesChips(
    label: String,
    options: List<Int>,
    selected: Int,
    onSelect: (Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (mins in options) {
                FilterChip(
                    selected = mins == selected,
                    onClick = { onSelect(mins) },
                    label = { Text(stringResource(R.string.duration_minutes_short, mins)) },
                )
            }
        }
    }
}

@Composable
private fun formatRuleDays(days: List<Int>): String {
    val set = days.toSet()
    val locale = LocalConfiguration.current.locales[0]
    return when {
        set == setOf(0, 1, 2, 3, 4) -> stringResource(R.string.my_buses_days_weekdays)
        set == setOf(5, 6) -> stringResource(R.string.my_buses_days_weekends)
        set.size == 7 -> stringResource(R.string.my_buses_days_everyday)
        set.isEmpty() -> stringResource(R.string.my_buses_days_none)
        else -> set.sorted().joinToString(", ") { DayOfWeek.of(it + 1).getDisplayName(TextStyle.SHORT, locale) }
    }
}

/** The routes calling at a stop, in the order the app lists routes. */
private fun routesAt(overlay: MapOverlay?, stopId: String): List<MapOverlayData.RouteInfo> {
    val ids = overlay?.network?.routesByStop?.get(stopId).orEmpty().toSet()
    return overlay?.orderedRoutes?.filter { it.id in ids }.orEmpty()
}

/** Which way a stop's buses go, which tells apart two stops of one name across a street. */
@Composable
private fun StopSide(stop: MapOverlayData.StopInfo?, showsCode: Boolean) {
    val direction = stop?.facing?.let { Compass.direction(it)?.boundLabel }
    val code = stop?.code?.takeIf { showsCode && it.isNotBlank() }
    if (direction == null && code == null) return
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (direction != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    directionArrow(direction),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = localizedDirectionName(direction),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (code != null) {
            Text(code, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private const val MAX_ROUTE_BADGES = 6

private fun formatMinuteOfDay(minuteOfDay: Int, timeText: TimeText): String {
    val clamped = minuteOfDay.coerceIn(0, 23 * 60 + 59)
    val instant = LocalDate.of(2026, 1, 5)
        .atTime(LocalTime.of(clamped / 60, clamped % 60))
        .atZone(timeText.zoneId)
        .toInstant()
    return timeText.clock(instant)
}
