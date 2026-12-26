package dev.kosuke.routeline.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.kosuke.routeline.R
import dev.kosuke.routeline.core.DayType
import dev.kosuke.routeline.core.PunctualityTable
import dev.kosuke.routeline.core.ServiceDate
import dev.kosuke.routeline.map.MapOverlay
import dev.kosuke.routeline.support.RoutePalette
import dev.kosuke.routeline.support.TimeText
import java.time.Instant
import kotlin.math.roundToInt

private val COLOR_EARLY = Color(0xFF2563EB)
private val COLOR_ON_TIME = Color(0xFF16A34A)
private val COLOR_LATE = Color(0xFFEA580C)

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
                isDark = isDark,
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.punctuality_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() },
                )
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
            // Controls: DayType + Scope
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                FilterChip(
                    selected = selectedDayType == DayType.WEEKDAY,
                    onClick = { selectedDayType = DayType.WEEKDAY },
                    label = { Text(stringResource(R.string.punctuality_weekdays)) },
                )
                FilterChip(
                    selected = selectedDayType == DayType.WEEKEND,
                    onClick = { selectedDayType = DayType.WEEKEND },
                    label = { Text(stringResource(R.string.punctuality_weekends)) },
                )
            }

            if (stopId != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    FilterChip(
                        selected = stopOnly,
                        onClick = { stopOnly = true },
                        label = { Text(stringResource(R.string.punctuality_this_stop)) },
                    )
                    FilterChip(
                        selected = !stopOnly,
                        onClick = { stopOnly = false },
                        label = { Text(stringResource(R.string.punctuality_whole_route)) },
                    )
                }
            }

            if (totals == null || hourlySlices.isEmpty()) {
                Text(
                    text = stringResource(R.string.punctuality_no_data),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            } else {
                // Summary percentages card
                val earlyPct = (totals.earlyShare * 100.0).roundToInt()
                val onTimePct = (totals.onTimeShare * 100.0).roundToInt()
                val latePct = (totals.lateShare * 100.0).roundToInt()

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    tonalElevation = 2.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics(mergeDescendants = true) {},
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(12.dp),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            SummaryPctCell(stringResource(R.string.punctuality_early), earlyPct, COLOR_EARLY)
                            SummaryPctCell(stringResource(R.string.punctuality_on_time), onTimePct, COLOR_ON_TIME)
                            SummaryPctCell(stringResource(R.string.punctuality_late), latePct, COLOR_LATE)
                        }
                        Text(
                            text = pluralStringResource(R.plurals.punctuality_arrivals_count, totals.n, totals.n),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // Chart 1: Stacked hourly % bar chart
                Text(
                    text = stringResource(R.string.punctuality_hourly_chart),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() },
                )

                val gridColor = MaterialTheme.colorScheme.outlineVariant
                val ruleColor = MaterialTheme.colorScheme.primary
                val stackedA11y = stringResource(R.string.punctuality_hourly_chart)

                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .semantics { contentDescription = stackedA11y }
                        .pointerInput(sliceByHour) {
                            detectTapGestures { offset ->
                                if (size.width <= 0) return@detectTapGestures
                                val barWidth = size.width / 24f
                                val hour = (offset.x / barWidth).toInt().coerceIn(0, 23)
                                if (hour in sliceByHour) {
                                    inspectedHour = hour
                                }
                            }
                        },
                ) {
                    val slotW = size.width / 24f
                    val barW = (slotW * 0.72f).coerceAtLeast(2f)
                    val padX = (slotW - barW) * 0.5f

                    // Baseline
                    drawLine(
                        color = gridColor,
                        start = Offset(0f, size.height),
                        end = Offset(size.width, size.height),
                        strokeWidth = 1.5f,
                    )

                    for (h in 0..23) {
                        val slice = sliceByHour[h] ?: continue
                        val x = h * slotW + padX
                        val cell = slice.cell
                        val earlyH = (cell.earlyShare * size.height).toFloat()
                        val onTimeH = (cell.onTimeShare * size.height).toFloat()
                        val lateH = (size.height - earlyH - onTimeH).coerceAtLeast(0f)

                        // Bottom: On time (green), Middle: Early (blue), Top: Late (orange)
                        var curBottom = size.height
                        if (onTimeH > 0f) {
                            drawRect(
                                color = COLOR_ON_TIME,
                                topLeft = Offset(x, curBottom - onTimeH),
                                size = Size(barW, onTimeH),
                            )
                            curBottom -= onTimeH
                        }
                        if (earlyH > 0f) {
                            drawRect(
                                color = COLOR_EARLY,
                                topLeft = Offset(x, curBottom - earlyH),
                                size = Size(barW, earlyH),
                            )
                            curBottom -= earlyH
                        }
                        if (lateH > 0f) {
                            drawRect(
                                color = COLOR_LATE,
                                topLeft = Offset(x, 0f),
                                size = Size(barW, curBottom),
                            )
                        }

                        if (inspectedSlice?.hour == h) {
                            drawRect(
                                color = Color.White.copy(alpha = 0.25f),
                                topLeft = Offset(x, 0f),
                                size = Size(barW, size.height),
                            )
                        }
                    }

                    // Current hour dashed vertical rule
                    val ruleX = (currentHour + 0.5f) * slotW
                    drawLine(
                        color = ruleColor,
                        start = Offset(ruleX, 0f),
                        end = Offset(ruleX, size.height),
                        strokeWidth = 2.5f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)),
                    )
                }

                // Hour axis labels + tap readout
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(formatHourLabel(0, timeText), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(formatHourLabel(6, timeText), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(formatHourLabel(12, timeText), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(formatHourLabel(18, timeText), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(formatHourLabel(23, timeText), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                Text(
                    text = if (inspectedSlice != null) {
                        val c = inspectedSlice.cell
                        stringResource(
                            R.string.punctuality_inspect_hour,
                            inspectedSlice.hour,
                            formatSignedMin(c.p10),
                            formatSignedMin(c.p50),
                            formatSignedMin(c.p90),
                            c.n,
                        )
                    } else {
                        stringResource(R.string.punctuality_tap_hour_hint)
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium,
                )

                if (effectiveStopId != null) {
                    Text(
                        text = stringResource(R.string.punctuality_two_hour_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // Chart 2: Spread range chart (p10..p90 + median dot relative to 0-min line)
                Text(
                    text = stringResource(R.string.punctuality_spread_chart),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .semantics { heading() },
                )

                val minSec = -300f // -5 min
                val maxSec = 900f // +15 min
                val dotColor = MaterialTheme.colorScheme.onSurface
                val spreadColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                val spreadA11y = stringResource(R.string.punctuality_spread_chart)

                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(130.dp)
                        .semantics { contentDescription = spreadA11y },
                ) {
                    val slotW = size.width / 24f
                    val barW = (slotW * 0.45f).coerceAtLeast(3f)

                    fun yForSec(sec: Float): Float {
                        val norm = ((sec - minSec) / (maxSec - minSec)).coerceIn(0f, 1f)
                        return size.height * (1f - norm)
                    }

                    // 0-minute timetable reference line
                    val zeroY = yForSec(0f)
                    drawLine(
                        color = COLOR_ON_TIME,
                        start = Offset(0f, zeroY),
                        end = Offset(size.width, zeroY),
                        strokeWidth = 2f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)),
                    )

                    for (h in 0..23) {
                        val slice = sliceByHour[h] ?: continue
                        val c = slice.cell
                        val cx = (h + 0.5f) * slotW
                        val yTop = yForSec(c.p90.toFloat())
                        val yBot = yForSec(c.p10.toFloat())
                        val yMed = yForSec(c.p50.toFloat())

                        drawRect(
                            color = spreadColor,
                            topLeft = Offset(cx - barW * 0.5f, minOf(yTop, yBot)),
                            size = Size(barW, kotlin.math.abs(yBot - yTop).coerceAtLeast(3f)),
                        )
                        drawCircle(
                            color = dotColor,
                            radius = (barW * 0.55f).coerceIn(3f, 6f),
                            center = Offset(cx, yMed),
                        )
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        "${formatHourLabel(0, timeText)} (\u22125m..+15m)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "${formatHourLabel(12, timeText)} (0m)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        formatHourLabel(23, timeText),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            HorizontalDivider()

            // Footer
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.punctuality_footer_thresholds),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (punctuality.firstDay.isNotBlank() && punctuality.lastDay.isNotBlank()) {
                    Text(
                        text = pluralStringResource(
                            R.plurals.punctuality_footer_days,
                            punctuality.days,
                            punctuality.firstDay,
                            punctuality.lastDay,
                            punctuality.days,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (punctuality.days in 1..6) {
                    Text(
                        text = stringResource(R.string.punctuality_rough_estimate),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFD97706),
                    )
                }
            }
        }
    }
}

@Composable
private fun SummaryPctCell(label: String, pct: Int, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = "$pct%",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = color,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun formatSignedMin(seconds: Int): String {
    val mins = (seconds / 60.0).roundToInt()
    return when {
        mins > 0 -> "+${mins}m"
        mins < 0 -> "\u2212${-mins}m"
        else -> "0m"
    }
}
