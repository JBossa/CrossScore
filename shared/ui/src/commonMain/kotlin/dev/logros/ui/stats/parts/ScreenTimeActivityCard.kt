package dev.logros.ui.stats.parts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.logros.core.metrics.MonthlyActivityPoint
import dev.logros.ui.design.GlassPanel
import dev.logros.ui.design.Pill
import dev.logros.ui.design.PillEmphasis
import dev.logros.ui.design.focusGlow
import dev.logros.ui.games.formatOneDecimal
import dev.logros.ui.games.formatThousands
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PillShape

enum class ActivityRange(val label: String, val months: Int?) {
    SIX_MONTHS("6 meses", 6),
    TWELVE_MONTHS("12 meses", 12),
    ALL("Todo", null),
}

fun statsRangeTag(range: ActivityRange): String = "stats-range-${range.name}"
fun statsMonthBarTag(index: Int): String = "stats-month-bar-$index"

/**
 * Tarjeta de actividad estilo Tiempo en pantalla: selector de rango temporal, cabecera con total, promedio mensual
 * y mejor mes, barras interactivas con línea punteada de promedio, ejes X/Y y detalle al tocar cualquier mes.
 */
@Composable
fun ScreenTimeActivityCard(
    monthly: List<MonthlyActivityPoint>,
    modifier: Modifier = Modifier,
) {
    val p = Logros.palette
    var range by remember { mutableStateOf(ActivityRange.TWELVE_MONTHS) }
    val shown = remember(monthly, range) {
        val limit = range.months
        if (limit == null || monthly.size <= limit) monthly else monthly.takeLast(limit)
    }
    var selectedIdx by remember(shown) { mutableStateOf<Int?>(null) }
    val selected = selectedIdx?.takeIf { it in shown.indices }?.let(shown::get)

    val total = shown.sumOf { it.unlocks }
    val avg = if (shown.isEmpty()) 0.0 else total.toDouble() / shown.size
    val best = shown.maxByOrNull { it.unlocks }
    val rawMax = shown.maxOfOrNull { it.unlocks } ?: 0
    val max = rawMax.coerceAtLeast(1)
    val mid = max / 2
    val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
    val axisStyle = Logros.type.label.copy(fontSize = 10.sp, lineHeight = 12.sp)

    GlassPanel(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Actividad en el tiempo", style = Logros.type.title, color = p.text)
                val subtitle = if (selected != null) {
                    val unlocksTxt = if (selected.unlocks == 1) "1 logro" else "${formatThousands(selected.unlocks)} logros"
                    val compTxt = when (selected.completions) {
                        0 -> ""
                        1 -> " · 1 completado"
                        else -> " · ${selected.completions} completados"
                    }
                    "${yearMonthFullLabel(selected.month)}: $unlocksTxt$compTxt"
                } else {
                    "Promedio mensual: ${formatOneDecimal(avg)} logros · Total: ${formatThousands(total)}"
                }
                Text(
                    subtitle,
                    style = Logros.type.label,
                    color = if (selected != null) p.accentLine else p.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ActivityRange.entries.forEach { option ->
                    Pill(
                        text = option.label,
                        modifier = Modifier
                            .testTag(statsRangeTag(option))
                            .focusGlow(PillShape, grow = false)
                            .clickable(interactionSource = null, indication = null, role = Role.Button) { range = option },
                        emphasis = if (range == option) PillEmphasis.ACCENT else PillEmphasis.GLASS,
                    )
                }
            }
        }

        if (shown.isEmpty()) {
            Text(
                "Sin desbloqueos con fecha todavía.",
                style = Logros.type.body,
                color = p.textMuted,
                modifier = Modifier.padding(top = 14.dp),
            )
            return@GlassPanel
        }

        Row(
            Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SummaryMetric("Total en periodo", formatThousands(total), Modifier.weight(1f))
            SummaryMetric("Media mensual", "${formatOneDecimal(avg)} / mes", Modifier.weight(1f))
            if (best != null && best.unlocks > 0) {
                SummaryMetric(
                    "Mejor mes",
                    "${yearMonthShortLabel(best.month)} (${formatThousands(best.unlocks)})",
                    Modifier.weight(1f),
                )
            }
        }

        Column(Modifier.fillMaxWidth().height(180.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                Modifier.fillMaxWidth().weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    Canvas(Modifier.fillMaxSize()) {
                        val lineStroke = 1.dp.toPx()
                        drawLine(p.border.copy(alpha = 0.45f), Offset(0f, 0f), Offset(size.width, 0f), lineStroke)
                        drawLine(
                            p.border.copy(alpha = 0.35f),
                            Offset(0f, size.height * 0.5f),
                            Offset(size.width, size.height * 0.5f),
                            lineStroke,
                            pathEffect = dash,
                        )
                        drawLine(
                            p.border.copy(alpha = 0.65f),
                            Offset(0f, size.height),
                            Offset(size.width, size.height),
                            lineStroke,
                        )
                        if (rawMax > 0 && avg > 0.0) {
                            val avgY = size.height * (1f - (avg.toFloat() / max).coerceIn(0f, 1f))
                            drawLine(
                                color = p.accentLine.copy(alpha = 0.7f),
                                start = Offset(0f, avgY),
                                end = Offset(size.width, avgY),
                                strokeWidth = 1.4.dp.toPx(),
                                pathEffect = dash,
                            )
                        }
                    }
                    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.Bottom) {
                        shown.forEachIndexed { idx, point ->
                            val isSelected = selectedIdx == idx
                            val isLast = idx == shown.lastIndex
                            val color = when {
                                point.unlocks == 0 -> p.track
                                isSelected -> p.accentLine
                                selectedIdx != null -> p.accentLine.copy(alpha = 0.35f)
                                isLast -> p.accentLine
                                else -> p.accentLine.copy(alpha = 0.65f)
                            }
                            Box(
                                Modifier
                                    .testTag(statsMonthBarTag(idx))
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .focusProperties { canFocus = false }
                                    .clickable(interactionSource = null, indication = null, role = Role.Button) {
                                        selectedIdx = if (selectedIdx == idx) null else idx
                                    },
                                contentAlignment = Alignment.BottomCenter,
                            ) {
                                val widthFraction = when {
                                    shown.size <= 6 -> 0.42f
                                    shown.size <= 14 -> 0.55f
                                    else -> 0.72f
                                }
                                Box(
                                    Modifier
                                        .fillMaxWidth(widthFraction)
                                        .heightIn(min = 3.dp)
                                        .fillMaxHeight(point.unlocks.toFloat() / max)
                                        .background(color, PillShape),
                                )
                            }
                        }
                    }
                }
                Column(
                    Modifier.fillMaxHeight().width(36.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End,
                ) {
                    Text(formatThousands(rawMax), style = axisStyle, color = p.textMuted, textAlign = TextAlign.End)
                    if (mid > 0 && mid < rawMax) {
                        Text(formatThousands(mid), style = axisStyle, color = p.textMuted.copy(alpha = 0.75f), textAlign = TextAlign.End)
                    }
                    Text("0", style = axisStyle, color = p.textMuted, textAlign = TextAlign.End)
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(end = 44.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(yearMonthShortLabel(shown.first().month), style = axisStyle, color = p.textMuted)
                if (shown.size >= 3) {
                    Text(yearMonthShortLabel(shown[shown.size / 2].month), style = axisStyle, color = p.textMuted)
                }
                if (shown.size >= 2) {
                    Text(yearMonthShortLabel(shown.last().month), style = axisStyle, color = p.textMuted)
                }
            }
        }
    }
}

@Composable
private fun SummaryMetric(label: String, value: String, modifier: Modifier = Modifier) {
    val p = Logros.palette
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = Logros.type.label, color = p.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            value,
            style = Logros.type.body.copy(fontWeight = FontWeight.SemiBold, fontSize = 15.sp),
            color = p.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
