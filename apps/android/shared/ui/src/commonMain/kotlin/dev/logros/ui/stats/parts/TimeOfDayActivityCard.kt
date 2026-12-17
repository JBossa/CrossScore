package dev.logros.ui.stats.parts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.logros.core.metrics.DayPeriod
import dev.logros.core.metrics.DistributionSlice
import dev.logros.core.metrics.HourlyActivityPoint
import dev.logros.core.metrics.TimeOfDayActivity
import dev.logros.core.model.Platform
import dev.logros.ui.components.ProgressBar
import dev.logros.ui.design.GlassPanel
import dev.logros.ui.design.bringIntoViewWithHalo
import dev.logros.ui.design.focusGlow
import dev.logros.ui.games.formatOneDecimal
import dev.logros.ui.games.formatThousands
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PillShape
import dev.logros.ui.theme.TileShape
import kotlin.math.roundToInt

const val STATS_TIME_OF_DAY_CARD_TAG = "stats-time-of-day-card"
fun statsHourBarTag(hour: Int): String = "stats-hour-bar-$hour"

/** Tarjeta de actividad por hora del día (00h–23h) y reparto por franja horaria en zona local. */
@Composable
fun TimeOfDayActivityCard(
    timeOfDay: TimeOfDayActivity,
    undatedUnlocks: Int = 0,
    platform: Platform? = null,
    wide: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val p = Logros.palette
    val color = platform?.let { statsPlatformColor(it, p) } ?: p.accentLine
    var selectedHour by remember(timeOfDay, platform) { mutableStateOf<Int?>(null) }
    val selected = selectedHour?.let { h -> timeOfDay.hours.firstOrNull { it.hour == h } }
    val totalDated = remember(timeOfDay) { timeOfDay.hours.sumOf { it.unlocks } }
    val peakHourPoint = remember(timeOfDay) {
        timeOfDay.peakHour ?: timeOfDay.hours.maxByOrNull { it.unlocks }?.takeIf { it.unlocks > 0 }
    }
    val peakPeriodSlice = remember(timeOfDay) {
        timeOfDay.peakPeriod ?: timeOfDay.periods.maxByOrNull { it.count }?.takeIf { it.count > 0 }
    }

    GlassPanel(modifier.fillMaxWidth().testTag(STATS_TIME_OF_DAY_CARD_TAG)) {
        Text("Actividad por hora del día", style = Logros.type.title, color = p.text)
        if (undatedUnlocks > 0) {
            Text(
                if (undatedUnlocks == 1) {
                    "1 logro sin fecha queda fuera del cálculo por hora."
                } else {
                    "${formatThousands(undatedUnlocks)} logros sin fecha quedan fuera del cálculo por hora."
                },
                style = Logros.type.label,
                color = p.textMuted,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        if (totalDated == 0 || timeOfDay.hours.isEmpty()) {
            Text(
                "Sin desbloqueos con fecha todavía.",
                style = Logros.type.body,
                color = p.textMuted,
                modifier = Modifier.padding(top = 12.dp),
            )
            return@GlassPanel
        }

        Row(
            Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TimeOfDayMetric(
                label = "Hora pico",
                value = peakHourPoint?.let {
                    val pct = (it.unlocks * 100.0 / totalDated).roundToInt()
                    "${formatHourRange(it.hour)} (${formatThousands(it.unlocks)} · $pct%)"
                } ?: "—",
                modifier = Modifier.weight(1f),
            )
            TimeOfDayMetric(
                label = "Franja favorita",
                value = peakPeriodSlice?.let {
                    "${dayPeriodLabel(it.key)} · ${dayPeriodRange(it.key)} (${(it.fraction * 100.0).roundToInt()}%)"
                } ?: "—",
                modifier = Modifier.weight(1f),
            )
        }

        val defaultSummary = peakHourPoint?.let {
            "Mayor actividad entre ${formatHourRange(it.hour)}. Selecciona una hora para ver el detalle."
        } ?: "Selecciona una hora para ver el detalle."

        val hourlySection: @Composable (Modifier) -> Unit = { sectionMod ->
            Column(sectionMod, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    selected?.let { hourDescription(it, totalDated) } ?: defaultSummary,
                    style = Logros.type.label,
                    color = if (selected == null) p.textMuted else color,
                )
                HourlyBars(
                    hours = timeOfDay.hours,
                    totalDated = totalDated,
                    peakHour = peakHourPoint?.hour,
                    selectedHour = selectedHour,
                    color = color,
                    platform = platform,
                ) { hour ->
                    selectedHour = hour.takeUnless { it == selectedHour }
                }
            }
        }

        val periodsSection: @Composable (Modifier) -> Unit = { sectionMod ->
            Column(sectionMod, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Por franja del día",
                    style = Logros.type.body.copy(fontWeight = FontWeight.SemiBold),
                    color = p.text,
                )
                timeOfDay.periods.forEach { slice ->
                    PeriodDistributionRow(
                        slice = slice,
                        color = platform?.let { statsPlatformColor(it, p) } ?: dayPeriodColor(slice.key, p),
                    )
                }
            }
        }

        if (wide) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                hourlySection(Modifier.weight(1.45f))
                periodsSection(Modifier.weight(1f))
            }
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                hourlySection(Modifier.fillMaxWidth())
                periodsSection(Modifier.fillMaxWidth())
            }
        }
    }
}

private fun hourDescription(point: HourlyActivityPoint, totalDated: Int): String {
    val unlocks = if (point.unlocks == 1) "1 logro" else "${formatThousands(point.unlocks)} logros"
    val percent = formatOneDecimal(if (totalDated > 0) point.unlocks * 100.0 / totalDated else 0.0)
    return "${formatHourRange(point.hour)}: $unlocks ($percent%)"
}

@Composable
private fun HourlyBars(
    hours: List<HourlyActivityPoint>,
    totalDated: Int,
    peakHour: Int?,
    selectedHour: Int?,
    color: Color,
    platform: Platform?,
    onSelect: (Int) -> Unit,
) {
    val p = Logros.palette
    val rawMax = hours.maxOf { it.unlocks }
    val peak = rawMax.coerceAtLeast(1)
    val labelStyle = Logros.type.label.copy(fontSize = 10.sp, lineHeight = 12.sp)
    val plotHeight = 116.dp
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Column(
            Modifier.height(plotHeight),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.End,
        ) {
            Text(formatThousands(rawMax), style = labelStyle, color = p.textMuted)
            Text("0", style = labelStyle, color = p.textMuted)
        }
        BoxWithConstraints(Modifier.weight(1f)) {
            val chartWidth = maxOf(maxWidth, 22.dp * hours.size)
            val scroll = key(platform) { rememberScrollState() }
            Column(
                Modifier.horizontalScroll(scroll).width(chartWidth),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(Modifier.fillMaxWidth().height(plotHeight)) {
                    Canvas(Modifier.fillMaxSize()) {
                        val stroke = 1.dp.toPx()
                        for (y in listOf(stroke, size.height / 2, size.height - stroke)) {
                            drawLine(p.track, Offset(0f, y), Offset(size.width, y), stroke)
                        }
                    }
                    Row(Modifier.fillMaxSize().selectableGroup()) {
                        hours.forEach { point ->
                            val isSelected = point.hour == selectedHour
                            val isPeak = point.hour == peakHour
                            val fill = when {
                                isSelected -> color
                                point.unlocks == 0 -> p.track
                                selectedHour != null -> color.copy(alpha = 0.45f)
                                isPeak -> color
                                else -> color.copy(alpha = 0.72f)
                            }
                            Box(
                                Modifier.weight(1f).fillMaxHeight()
                                    .testTag(statsHourBarTag(point.hour))
                                    .semantics { contentDescription = hourDescription(point, totalDated) }
                                    .bringIntoViewWithHalo(horizontal = 4.dp)
                                    .focusGlow(TileShape, grow = false)
                                    .selectable(
                                        selected = isSelected,
                                        interactionSource = null,
                                        indication = null,
                                        role = Role.Button,
                                    ) { onSelect(point.hour) },
                                contentAlignment = Alignment.BottomCenter,
                            ) {
                                Box(
                                    Modifier.fillMaxWidth(0.62f).heightIn(min = 3.dp)
                                        .fillMaxHeight(point.unlocks.toFloat() / peak)
                                        .background(fill, PillShape),
                                )
                            }
                        }
                    }
                }
                if (hours.size == 24) {
                    Row(Modifier.fillMaxWidth()) {
                        Box(Modifier.weight(4f), contentAlignment = Alignment.CenterStart) {
                            Text(formatHourShort(0), style = labelStyle, color = p.textMuted, maxLines = 1, softWrap = false)
                        }
                        Box(Modifier.weight(5f), contentAlignment = Alignment.Center) {
                            Text(formatHourShort(6), style = labelStyle, color = p.textMuted, maxLines = 1, softWrap = false)
                        }
                        Spacer(Modifier.weight(1f))
                        Box(Modifier.weight(5f), contentAlignment = Alignment.Center) {
                            Text(formatHourShort(12), style = labelStyle, color = p.textMuted, maxLines = 1, softWrap = false)
                        }
                        Spacer(Modifier.weight(2f))
                        Box(Modifier.weight(3f), contentAlignment = Alignment.Center) {
                            Text(formatHourShort(18), style = labelStyle, color = p.textMuted, maxLines = 1, softWrap = false)
                        }
                        Box(Modifier.weight(4f), contentAlignment = Alignment.CenterEnd) {
                            Text(formatHourShort(23), style = labelStyle, color = p.textMuted, maxLines = 1, softWrap = false)
                        }
                    }
                } else {
                    Row(Modifier.fillMaxWidth()) {
                        hours.forEach { point ->
                            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                if (point.hour in setOf(0, 6, 12, 18, 23)) {
                                    Text(
                                        formatHourShort(point.hour),
                                        style = labelStyle,
                                        color = p.textMuted,
                                        textAlign = TextAlign.Center,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PeriodDistributionRow(slice: DistributionSlice<DayPeriod>, color: Color) {
    val p = Logros.palette
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${dayPeriodLabel(slice.key)} (${dayPeriodRange(slice.key)})",
                style = Logros.type.label,
                color = p.text,
                modifier = Modifier.weight(1f),
            )
            Text(
                "${formatThousands(slice.count)} (${(slice.fraction * 100.0).roundToInt()}%)",
                style = Logros.type.label,
                color = p.textMuted,
                textAlign = TextAlign.End,
            )
        }
        ProgressBar(
            fraction = slice.fraction.toFloat(),
            color = color,
            height = 5.dp,
            trackColor = p.track,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun TimeOfDayMetric(label: String, value: String, modifier: Modifier = Modifier) {
    val p = Logros.palette
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = Logros.type.label, color = p.textMuted)
        Text(value, style = Logros.type.body.copy(fontWeight = FontWeight.SemiBold, fontSize = 15.sp), color = p.text)
    }
}
