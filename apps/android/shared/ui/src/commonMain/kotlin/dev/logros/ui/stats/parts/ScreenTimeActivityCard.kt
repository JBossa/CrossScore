package dev.logros.ui.stats.parts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.logros.core.metrics.MonthlyActivityPoint
import dev.logros.core.model.Platform
import dev.logros.ui.design.GlassPanel
import dev.logros.ui.design.Pill
import dev.logros.ui.design.PillEmphasis
import dev.logros.ui.design.bringIntoViewWithHalo
import dev.logros.ui.design.focusGlow
import dev.logros.ui.games.formatOneDecimal
import dev.logros.ui.games.formatThousands
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PillShape
import dev.logros.ui.theme.TileShape

enum class ActivityRange(val label: String, val months: Int?) {
    SIX_MONTHS("6 meses", 6),
    TWELVE_MONTHS("12 meses", 12),
    ALL("Todo", null),
}

fun statsRangeTag(range: ActivityRange): String = "stats-range-${range.name}"
fun statsMonthBarTag(index: Int): String = "stats-month-bar-$index"

@Composable
fun ScreenTimeActivityCard(
    monthly: List<MonthlyActivityPoint>,
    modifier: Modifier = Modifier,
    platform: Platform? = null,
) {
    val p = Logros.palette
    val color = platform?.let { statsPlatformColor(it, p) } ?: p.accentLine
    var range by rememberSaveable { mutableStateOf(ActivityRange.TWELVE_MONTHS) }
    val shown = remember(monthly, range) { range.months?.let(monthly::takeLast) ?: monthly }
    var selectedIndex by remember(shown, range, platform) { mutableStateOf<Int?>(null) }
    val selected = selectedIndex?.let(shown::getOrNull)
    val summary = remember(shown) {
        val total = shown.sumOf { it.unlocks.toLong() }
        val average = if (shown.isEmpty()) 0.0 else total.toDouble() / shown.size
        ActivitySummary(total, average, shown.maxByOrNull { it.unlocks })
    }

    GlassPanel(modifier.fillMaxWidth()) {
        Text("Actividad en el tiempo", style = Logros.type.title, color = p.text)
        if (shown.isEmpty()) {
            Text(
                "Sin desbloqueos con fecha todavía.",
                style = Logros.type.body, color = p.textMuted, modifier = Modifier.padding(top = 12.dp),
            )
            return@GlassPanel
        }
        Row(
            Modifier.fillMaxWidth()
                .selectableGroup()
                .horizontalScroll(rememberScrollState())
                .padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ActivityRange.entries.forEach { option ->
                val isSelected = range == option
                Box(
                    Modifier
                        .heightIn(min = 48.dp)
                        .testTag(statsRangeTag(option))
                        .focusGlow(PillShape, grow = false)
                        .selectable(
                            selected = isSelected, interactionSource = null, indication = null, role = Role.Tab,
                        ) { range = option },
                    contentAlignment = Alignment.Center,
                ) {
                    Pill(text = option.label, emphasis = if (isSelected) PillEmphasis.ACCENT else PillEmphasis.GLASS)
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SummaryMetric("Total en periodo", formatLongThousands(summary.total), Modifier.weight(1f))
            SummaryMetric("Media mensual", "${formatOneDecimal(summary.average)} / mes", Modifier.weight(1f))
            summary.best?.takeIf { it.unlocks > 0 }?.let {
                SummaryMetric("Mejor mes", "${yearMonthShortLabel(it.month)} (${formatThousands(it.unlocks)})", Modifier.weight(1f))
            }
        }

        Text(
            selected?.let(::monthDescription) ?: "Selecciona un mes para ver su actividad.",
            modifier = Modifier.padding(bottom = 8.dp),
            style = Logros.type.label,
            color = if (selected == null) p.textMuted else color,
        )
        MonthlyBars(shown, selectedIndex, summary.average, color, range, platform) { index ->
            selectedIndex = index.takeUnless { it == selectedIndex }
        }
    }
}

private data class ActivitySummary(val total: Long, val average: Double, val best: MonthlyActivityPoint?)

private fun monthDescription(point: MonthlyActivityPoint): String {
    val unlocks = if (point.unlocks == 1) "1 logro" else "${formatThousands(point.unlocks)} logros"
    val completions = when (point.completions) {
        0 -> ""
        1 -> " · 1 completado"
        else -> " · ${formatThousands(point.completions)} completados"
    }
    return "${yearMonthFullLabel(point.month)}: $unlocks$completions"
}

@Composable
private fun MonthlyBars(
    points: List<MonthlyActivityPoint>,
    selectedIndex: Int?,
    average: Double,
    color: Color,
    range: ActivityRange,
    platform: Platform?,
    onSelect: (Int) -> Unit,
) {
    val p = Logros.palette
    val rawMax = points.maxOf { it.unlocks }
    val peak = rawMax.coerceAtLeast(1)
    val labelStyle = Logros.type.label.copy(fontSize = 10.sp, lineHeight = 12.sp)
    val plotHeight = 124.dp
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
            val chartWidth = maxOf(maxWidth, 48.dp * points.size)
            // Cada mes conserva un área táctil de 48 dp, incluso al mostrar todo el historial.
            val scroll = key(range, platform) { rememberScrollState() }
            val labelsEvery = (points.size / 4).coerceIn(1, 3)
            Column(
                Modifier.horizontalScroll(scroll, reverseScrolling = true).width(chartWidth),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(Modifier.fillMaxWidth().height(plotHeight)) {
                    Canvas(Modifier.fillMaxSize()) {
                        val stroke = 1.dp.toPx()
                        for (y in listOf(stroke, size.height / 2, size.height - stroke)) {
                            drawLine(p.track, Offset(0f, y), Offset(size.width, y), stroke)
                        }
                        if (average > 0.0) {
                            val y = size.height * (1f - average.toFloat() / peak)
                            drawLine(
                                color.copy(alpha = 0.75f), Offset(0f, y), Offset(size.width, y), stroke,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)),
                            )
                        }
                    }
                    Row(Modifier.fillMaxSize().selectableGroup()) {
                        points.forEachIndexed { i, point ->
                            val isSelected = i == selectedIndex
                            val fill = when {
                                isSelected -> color
                                point.unlocks == 0 -> p.track
                                selectedIndex != null -> color.copy(alpha = 0.5f)
                                else -> color.copy(alpha = 0.8f)
                            }
                            Box(
                                Modifier.weight(1f).fillMaxHeight()
                                    .testTag(statsMonthBarTag(i))
                                    .semantics { contentDescription = monthDescription(point) }
                                    .bringIntoViewWithHalo(horizontal = 6.dp)
                                    .focusGlow(TileShape, grow = false)
                                    .selectable(
                                        selected = isSelected, interactionSource = null, indication = null, role = Role.Button,
                                    ) { onSelect(i) },
                                contentAlignment = Alignment.BottomCenter,
                            ) {
                                Box(
                                    Modifier.fillMaxWidth(0.48f).heightIn(min = 3.dp)
                                        .fillMaxHeight(point.unlocks.toFloat() / peak)
                                        .background(fill, PillShape),
                                )
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth()) {
                    points.forEachIndexed { i, point ->
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            if (i == 0 || i == points.lastIndex || i % labelsEvery == 0) {
                                Text(yearMonthShortLabel(point.month), style = labelStyle, color = p.textMuted, textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryMetric(label: String, value: String, modifier: Modifier = Modifier) {
    val p = Logros.palette
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = Logros.type.label, color = p.textMuted)
        Text(value, style = Logros.type.body.copy(fontWeight = FontWeight.SemiBold, fontSize = 15.sp), color = p.text)
    }
}
