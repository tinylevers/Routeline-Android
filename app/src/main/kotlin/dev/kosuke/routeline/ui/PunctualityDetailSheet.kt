package dev.kosuke.routeline.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.DayType
import dev.kosuke.routeline.core.PunctualityTable
import dev.kosuke.routeline.core.ServiceDate
import dev.kosuke.routeline.map.MapOverlay
import dev.kosuke.routeline.support.RoutePalette
import dev.kosuke.routeline.support.TimeText
import java.time.Instant
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Historical reliability detail sheet featuring `DayType` and Stop/Route scope toggles,
 * summary breakdown, and two interactive Compose [Canvas] charts (stacked hourly percentages
 * with tap-to-inspect readout and 10th-90th percentile spread range with median markers).
 */
@Composable
fun PunctualityDetailSheet(
    routeId: String,
    stopId: String?,
    overlay: MapOverlay?,
    punctuality: PunctualityTable,
    now: Instant,
    timeText: TimeText,
    palette: RoutePalette,
    isDark: Boolean,
    hasBackTarget: Boolean,
    onBack: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    initialDayType: DayType? = null,
    initialWholeRoute: Boolean? = null,
) {
    val zoneId = timeText.zoneId
    val resolvedDayType = remember(now, zoneId, initialDayType) {
        initialDayType ?: DayType.from(ServiceDate.from(now, zoneId), zoneId)
    }
    var selectedDayType by remember(routeId, stopId, initialDayType) { mutableStateOf(resolvedDayType) }
    var stopOnly by remember(routeId, stopId, initialWholeRoute) {
        mutableStateOf(
            when {
                stopId == null -> false
                initialWholeRoute != null -> !initialWholeRoute
                else -> punctuality.totals(route = routeId, stop = stopId, dayType = resolvedDayType) != null
            },
        )
    }
    var inspectedHour by remember(routeId, stopId, selectedDayType, stopOnly) {
        mutableStateOf<Int?>(null)
    }

    val effectiveStopId = if (stopOnly) stopId else null
    val stopName = stopId?.let { overlay?.stops?.get(it)?.name }
    val currentHour = remember(now, zoneId) { now.atZone(zoneId).hour }

    val hourlySlices = remember(punctuality, routeId, effectiveStopId, selectedDayType) {
        punctuality.hourly(route = routeId, stop = effectiveStopId, dayType = selectedDayType)
    }
    val totals = remember(punctuality, routeId, effectiveStopId, selectedDayType) {
        punctuality.totals(route = routeId, stop = effectiveStopId, dayType = selectedDayType)
    }
    val sliceByHour = remember(hourlySlices) { hourlySlices.associateBy { it.hour } }
    val inspectedSlice = inspectedHour?.let { sliceByHour[it] } ?: hourlySlices.firstOrNull { it.hour == currentHour }

    Column(modifier = modifier.fillMaxSize()) {
        if (hasBackTarget) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
            ) {
                TextButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.action_back_to_stop))
                }
            }
        }

        // Header
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            RouteBadge(
                routeId = routeId,
                overlay = overlay,
                palette = palette,
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.punctuality_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() },
                )
                val routeName = overlay?.routes?.get(routeId)?.longName.orEmpty()
                if (routeName.isNotBlank()) Text(routeName, style = MaterialTheme.typography.bodySmall)
                if (stopName != null) {
                    Text(
                        text = stopName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_close))
            }
        }

        HorizontalDivider()

        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            Segments(
                options = listOf(
                    DayType.WEEKDAY to stringResource(R.string.punctuality_weekdays),
                    DayType.WEEKEND to stringResource(R.string.punctuality_weekends),
                ),
                selected = selectedDayType,
                onSelect = { selectedDayType = it },
            )
            if (stopId != null) {
                Segments(
                    options = listOf(
                        true to stringResource(R.string.punctuality_this_stop),
                        false to stringResource(R.string.punctuality_whole_route),
                    ),
                    selected = stopOnly,
                    onSelect = { stopOnly = it },
                )
            }

            if (hourlySlices.isEmpty()) {
                Text(
                    text = stringResource(R.string.punctuality_no_data),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            } else {
                // Today's hour is only marked on the graph of today's kind of day.
                val markedHour = currentHour.takeIf {
                    DayType.from(ServiceDate.from(now, zoneId), zoneId) == selectedDayType
                }

                if (totals != null) {
                    Heading(R.string.punctuality_all_day)
                    Row(modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
                        Figure(stringResource(R.string.punctuality_early), totals.earlyShare, StatusColors.early)
                        Figure(stringResource(R.string.punctuality_on_time), totals.onTimeShare, StatusColors.onTime)
                        Figure(stringResource(R.string.punctuality_late), totals.lateShare, StatusColors.late)
                    }
                    Note(pluralStringResource(R.plurals.punctuality_arrivals_count, totals.n, totals.n))
                }

                Heading(R.string.punctuality_hourly_chart)
                SharesChart(hourlySlices, inspectedHour, markedHour, timeText) { inspectedHour = it }
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Key(StatusColors.early, stringResource(R.string.punctuality_early))
                    Key(StatusColors.onTime, stringResource(R.string.punctuality_on_time))
                    Key(StatusColors.late, stringResource(R.string.punctuality_late))
                }
                HourDetails(hourlySlices.firstOrNull { it.hour == inspectedHour }, timeText)
                if (effectiveStopId != null) Note(stringResource(R.string.punctuality_two_hour_note))

                Heading(R.string.punctuality_spread_chart)
                SpreadChart(hourlySlices, markedHour, timeText)
                Note(stringResource(R.string.punctuality_spread_note))
            }

            HorizontalDivider()
            Heading(R.string.punctuality_about)
            Note(stringResource(R.string.punctuality_footer_thresholds))
            Note(
                stringResource(
                    R.string.punctuality_footer_days,
                    punctuality.days,
                    punctuality.firstDay,
                    punctuality.lastDay,
                    punctuality.observations,
                ),
            )
            if (punctuality.days < 7) {
                Text(
                    text = pluralStringResource(R.plurals.punctuality_rough_estimate, punctuality.days, punctuality.days),
                    style = MaterialTheme.typography.bodySmall,
                    color = StatusColors.late,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> Segments(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, (value, label) ->
            SegmentedButton(
                selected = value == selected,
                onClick = { onSelect(value) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
                label = { Text(label) },
            )
        }
    }
}

@Composable
private fun Heading(text: Int) {
    Text(
        text = stringResource(text),
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 4.dp).semantics { heading() },
    )
}

@Composable
private fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun RowScope.Figure(label: String, share: Double, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
        Text(
            text = "${(share * 100).roundToInt()}%",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = color,
        )
        Note(label)
    }
}

@Composable
private fun Key(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.size(10.dp).clip(RoundedCornerShape(2.dp)).background(color))
        Note(label)
    }
}

/** The words for the hour being touched. */
@Composable
private fun HourDetails(slice: PunctualityTable.HourSlice?, timeText: TimeText) {
    if (slice == null) {
        Note(stringResource(R.string.punctuality_tap_hour_hint))
        return
    }
    val cell = slice.cell
    Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.semantics(mergeDescendants = true) {}) {
        Text(
            text = "${formatHourLabel(slice.hour, timeText)} \u2013 ${formatHourLabel(slice.hour + 1, timeText)}",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = stringResource(
                R.string.punctuality_hour_shares,
                (cell.earlyShare * 100).roundToInt(),
                (cell.onTimeShare * 100).roundToInt(),
                (cell.lateShare * 100).roundToInt(),
            ),
            style = MaterialTheme.typography.bodySmall,
        )
        Note(
            stringResource(
                R.string.punctuality_hour_spread,
                signedMinutes(cell.p50),
                signedMinutes(cell.p10),
                signedMinutes(cell.p90),
                pluralStringResource(R.plurals.punctuality_arrivals_count, cell.n, cell.n),
            ),
        )
    }
}

/** "+3 min", "\u22122 min" or "on time" for a delay in seconds. */
@Composable
private fun signedMinutes(seconds: Int): String {
    val minutes = (seconds / 60.0).roundToInt()
    return when {
        minutes > 0 -> stringResource(R.string.punctuality_minutes_late, minutes)
        minutes < 0 -> stringResource(R.string.punctuality_minutes_early, -minutes)
        else -> stringResource(R.string.punctuality_exactly_on_time)
    }
}

/** How many buses of each hour were early (bottom), on time and late (top). */
@Composable
private fun SharesChart(
    slices: List<PunctualityTable.HourSlice>,
    selectedHour: Int?,
    markedHour: Int?,
    timeText: TimeText,
    onSelect: (Int) -> Unit,
) {
    val description = stringResource(R.string.punctuality_hourly_chart)
    HourChart(
        first = slices.first().hour,
        last = slices.last().hour,
        low = 0f,
        high = 100f,
        gridValues = listOf(0f, 50f, 100f),
        gridLabel = { "${it.roundToInt()}%" },
        timeText = timeText,
        description = description,
        markedHour = markedHour,
        onSelect = onSelect,
    ) { x, y, slot ->
        for (slice in slices) {
            val early = (slice.cell.earlyShare * 100).toFloat()
            val late = (slice.cell.lateShare * 100).toFloat()
            val dim = selectedHour != null && selectedHour != slice.hour
            val left = x(slice.hour) - slot * 0.4f
            listOf(
                Triple(0f, early, StatusColors.early),
                Triple(early, 100f - late, StatusColors.onTime),
                Triple(100f - late, 100f, StatusColors.late),
            ).forEach { (from, to, color) ->
                if (to > from) {
                    drawRect(
                        color = color,
                        topLeft = Offset(left, y(to)),
                        size = Size(slot * 0.8f, y(from) - y(to)),
                        alpha = if (dim) 0.4f else 1f,
                    )
                }
            }
        }
    }
}

/** Where 8 of 10 buses of each hour were against the timetable, with the middle bus as a dot. */
@Composable
private fun SpreadChart(slices: List<PunctualityTable.HourSlice>, markedHour: Int?, timeText: TimeText) {
    val description = stringResource(R.string.punctuality_spread_chart)
    // The scale fits the buses there were, in steps of five minutes, and always shows the timetable itself.
    val low = (floor(minOf(0.0, slices.minOf { it.cell.p10 } / 60.0) / 5.0) * 5.0).toFloat()
    val high = (ceil(maxOf(1.0, slices.maxOf { it.cell.p90 } / 60.0) / 5.0) * 5.0).toFloat()
    val step = if (high - low > 20f) 10 else 5
    val grid = (low.toInt()..high.toInt()).filter { it % step == 0 }.map { it.toFloat() }
    val zeroColor = MaterialTheme.colorScheme.onSurfaceVariant
    HourChart(
        first = slices.first().hour,
        last = slices.last().hour,
        low = low,
        high = high,
        gridValues = grid,
        gridLabel = { if (it > 0f) "+${it.roundToInt()}" else "${it.roundToInt()}" },
        timeText = timeText,
        description = description,
        markedHour = markedHour,
        onSelect = null,
    ) { x, y, slot ->
        drawLine(color = zeroColor, start = Offset(x(slices.first().hour) - slot, y(0f)), end = Offset(size.width, y(0f)), strokeWidth = 2f)
        for (slice in slices) {
            val cell = slice.cell
            val tint = when {
                cell.p50 > 300 -> StatusColors.late
                cell.p50 < -60 -> StatusColors.early
                else -> StatusColors.onTime
            }
            val top = y(cell.p90 / 60f)
            drawRect(
                color = tint.copy(alpha = 0.35f),
                topLeft = Offset(x(slice.hour) - slot * 0.3f, top),
                size = Size(slot * 0.6f, (y(cell.p10 / 60f) - top).coerceAtLeast(3f)),
            )
            drawCircle(color = tint, radius = (slot * 0.28f).coerceIn(3f, 9f), center = Offset(x(slice.hour), y(cell.p50 / 60f)))
        }
    }
}

/** A graph over the hours that have figures, with labelled grid lines and an hour every three along the bottom. */
@Composable
private fun HourChart(
    first: Int,
    last: Int,
    low: Float,
    high: Float,
    gridValues: List<Float>,
    gridLabel: (Float) -> String,
    timeText: TimeText,
    description: String,
    markedHour: Int?,
    onSelect: ((Int) -> Unit)?,
    marks: DrawScope.(x: (Int) -> Float, y: (Float) -> Float, slot: Float) -> Unit,
) {
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val ruleColor = MaterialTheme.colorScheme.onSurfaceVariant
    val count = last - first + 1
    val gutter = with(LocalDensity.current) { 40.sp.toPx() }
    val footer = with(LocalDensity.current) { 18.sp.toPx() }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(190.dp)
            .semantics { contentDescription = description }
            .then(
                if (onSelect == null) {
                    Modifier
                } else {
                    Modifier.pointerInput(first, last) {
                        detectTapGestures { offset ->
                            val slot = (size.width - gutter) / count
                            if (offset.x >= gutter && slot > 0f) {
                                onSelect((first + ((offset.x - gutter) / slot).toInt()).coerceIn(first, last))
                            }
                        }
                    }
                },
            ),
    ) {
        val plotHeight = size.height - footer
        val top = footer / 2
        val slot = (size.width - gutter) / count
        val x = { hour: Int -> gutter + (hour - first + 0.5f) * slot }
        val y = { value: Float -> top + (plotHeight - top) * (1f - (value - low) / (high - low)) }

        for (value in gridValues) {
            drawLine(color = gridColor, start = Offset(gutter, y(value)), end = Offset(size.width, y(value)), strokeWidth = 1f)
            val label = measurer.measure(gridLabel(value), labelStyle)
            drawText(label, topLeft = Offset(gutter - label.size.width - 6f, y(value) - label.size.height / 2f))
        }
        marks(x, y, slot)
        // Every third hour, or fewer when large text would run them into each other.
        val widest = measurer.measure(formatHourLabel(12, timeText), labelStyle).size.width
        val every = listOf(3, 6, 12).firstOrNull { it * slot > widest * 1.15f } ?: 12
        for (hour in first..last) {
            if (hour % every != 0) continue
            val label = measurer.measure(formatHourLabel(hour, timeText), labelStyle)
            val left = (x(hour) - label.size.width / 2f).coerceIn(0f, size.width - label.size.width)
            drawText(label, topLeft = Offset(left, plotHeight + 4f))
        }
        if (markedHour != null && markedHour in first..last) {
            val ruleX = x(markedHour) + slot / 2f
            drawLine(
                color = ruleColor,
                start = Offset(ruleX, top),
                end = Offset(ruleX, plotHeight),
                strokeWidth = 2f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)),
            )
        }
    }
}
