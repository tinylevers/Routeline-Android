package dev.kosuke.routeline.ui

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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.LinkHealth
import dev.kosuke.routeline.core.Schedule
import dev.kosuke.routeline.core.ServiceDate
import dev.kosuke.routeline.state.StoredTimetable
import dev.kosuke.routeline.state.TimetableRole
import dev.kosuke.routeline.state.TimetableUpdateResult
import dev.kosuke.routeline.support.Preferences
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * Multi-timetable management screen showing active, staged next, and previous timetables,
 * live-bus match rates, manual/automatic switching controls, manual update check, and
 * a missing-items report for favorites / My buses / saved trips not in the active timetable.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TimetablesScreen(
    storedTimetables: List<StoredTimetable>,
    pinnedTimetable: String?,
    isRefreshingTimetable: Boolean,
    updateResult: TimetableUpdateResult?,
    schedule: Schedule?,
    preferences: Preferences,
    onSwitchTimetable: (TimetableRole) -> Unit,
    onChooseAutomatically: () -> Unit,
    onRefreshTimetable: () -> Unit,
    onBack: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val missingSummary = remember(schedule, preferences) {
        if (schedule == null) {
            MissingTimetableItems()
        } else {
            val stopIds = schedule.stops.keys
            val favMissing = preferences.favoriteStops.count { it !in stopIds }
            val ruleMissing = preferences.watchRules.count { it.stopId.isNotBlank() && it.stopId !in stopIds }
            val tripMissing = preferences.savedTrips.count { trip ->
                val fromStop = trip.from.place?.stopId
                val toStop = trip.to.place?.stopId
                val viaMissing = trip.vias.any { v ->
                    val sid = v.end.place?.stopId
                    sid != null && sid !in stopIds
                }
                (fromStop != null && fromStop !in stopIds) ||
                    (toStop != null && toStop !in stopIds) ||
                    viaMissing
            }
            MissingTimetableItems(
                favorites = favMissing,
                myBuses = ruleMissing,
                savedTrips = tripMissing,
            )
        }
    }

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
                text = stringResource(R.string.timetables_title),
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
            item(key = "sec-on-phone") {
                Text(
                    text = stringResource(R.string.timetables_on_device),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.semantics { heading() },
                )
            }

            items(storedTimetables, key = { it.role.name }) { item ->
                TimetableCard(
                    item = item,
                    onUse = { onSwitchTimetable(item.role) },
                )
            }

            item(key = "switching-card") {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    tonalElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(14.dp),
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = stringResource(R.string.timetables_switching_label),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = stringResource(
                                    if (pinnedTimetable == null) {
                                        R.string.timetables_switching_auto
                                    } else {
                                        R.string.timetables_switching_manual
                                    },
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (pinnedTimetable != null) {
                            OutlinedButton(
                                onClick = onChooseAutomatically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(R.string.timetables_choose_auto))
                            }
                        }
                        Text(
                            text = stringResource(R.string.timetables_switching_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item(key = "updates-card") {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    tonalElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(14.dp),
                    ) {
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
                                        R.string.timetables_check_new
                                    },
                                ),
                            )
                        }
                        if (updateResult != null) {
                            val msgRes = when (updateResult) {
                                TimetableUpdateResult.UPDATED -> R.string.timetables_result_updated
                                TimetableUpdateResult.STAGED_NEXT -> R.string.timetables_result_staged
                                TimetableUpdateResult.UP_TO_DATE -> R.string.timetables_result_up_to_date
                                TimetableUpdateResult.FAILED -> R.string.timetables_result_failed
                                TimetableUpdateResult.UNREADABLE -> R.string.timetables_result_unreadable
                            }
                            Text(
                                text = stringResource(msgRes),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (updateResult == TimetableUpdateResult.FAILED ||
                                    updateResult == TimetableUpdateResult.UNREADABLE
                                ) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                }
            }

            if (missingSummary.hasAny) {
                item(key = "missing-header") {
                    Text(
                        text = stringResource(R.string.timetables_not_in_active),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .semantics { heading() },
                    )
                }
                item(key = "missing-card") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        tonalElevation = 2.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(14.dp),
                        ) {
                            if (missingSummary.favorites > 0) {
                                Text(
                                    text = stringResource(R.string.timetables_missing_favorites, missingSummary.favorites),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                            if (missingSummary.myBuses > 0) {
                                Text(
                                    text = stringResource(R.string.timetables_missing_my_buses, missingSummary.myBuses),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                            if (missingSummary.savedTrips > 0) {
                                Text(
                                    text = stringResource(R.string.timetables_missing_saved_trips, missingSummary.savedTrips),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                            Text(
                                text = stringResource(R.string.timetables_missing_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TimetableCard(
    item: StoredTimetable,
    onUse: () -> Unit,
) {
    val dateRange = formatServiceDateRange(item.index.start, item.index.end)
    val roleLabel = when (item.role) {
        TimetableRole.ACTIVE -> stringResource(R.string.timetables_role_active)
        TimetableRole.NEXT -> stringResource(R.string.timetables_role_next)
        TimetableRole.PREVIOUS -> stringResource(R.string.timetables_role_previous)
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        tonalElevation = if (item.role == TimetableRole.ACTIVE) 4.dp else 2.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(14.dp),
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = dateRange ?: item.index.feedVersion.ifBlank { roleLabel },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                if (item.role == TimetableRole.ACTIVE) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Text(
                            text = stringResource(R.string.timetables_in_use_badge),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            val metaParts = buildList {
                add(roleLabel)
                if (item.index.feedVersion.isNotBlank()) add("v${item.index.feedVersion}")
            }
            Text(
                text = metaParts.joinToString(" \u00B7 "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (item.rate.total > 0) {
                val matchColor = when {
                    item.rate.total < LinkHealth.FEWEST_BUSES -> MaterialTheme.colorScheme.onSurfaceVariant
                    item.rate.share >= LinkHealth.HEALTHY_SHARE -> Color(0xFF16A34A)
                    else -> Color(0xFFD97706)
                }
                Text(
                    text = stringResource(R.string.timetables_matches_buses, item.rate.matched, item.rate.total),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = matchColor,
                )
            }

            if (item.role != TimetableRole.ACTIVE) {
                Spacer(modifier = Modifier.width(4.dp))
                Button(
                    onClick = onUse,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.timetables_use_this))
                }
            }
        }
    }
}

private data class MissingTimetableItems(
    val favorites: Int = 0,
    val myBuses: Int = 0,
    val savedTrips: Int = 0,
) {
    val hasAny: Boolean get() = favorites > 0 || myBuses > 0 || savedTrips > 0
}

internal fun formatServiceDateRange(start: ServiceDate?, end: ServiceDate?): String? {
    val fmt = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    val startStr = start?.toLocalDate()?.format(fmt)
    val endStr = end?.toLocalDate()?.format(fmt)
    return when {
        startStr != null && endStr != null -> "$startStr \u2013 $endStr"
        startStr != null -> startStr
        endStr != null -> endStr
        else -> null
    }
}
