package dev.logros.ui.stats.parts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.logros.core.metrics.CumulativePoint
import dev.logros.core.metrics.YearMonth
import dev.logros.ui.design.GlassPanel
import dev.logros.ui.design.bringIntoViewWithHalo
import dev.logros.ui.design.focusGlow
import dev.logros.ui.games.formatOneDecimal
import dev.logros.ui.games.formatThousands
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PanelShape
import kotlin.math.abs

internal const val CUMULATIVE_CHART_TAG = "stats-cumulative-chart"

@Composable
fun CumulativeLineChartCard(
    points: List<CumulativePoint>,
    undatedUnlocks: Int = 0,
    modifier: Modifier = Modifier,
) {
    val p = Logros.palette
    GlassPanel(modifier.fillMaxWidth()) {
        Text("Progresión acumulada", style = Logros.type.title, color = p.text)
        if (undatedUnlocks > 0) {
            Text(
                "${formatThousands(undatedUnlocks)} logros sin fecha quedan fuera de la gráfica.",
                style = Logros.type.label,
                color = p.textMuted,
            )
        }
        if (points.isEmpty()) {
            Text(
                "Sin desbloqueos con fecha para graficar.",
                style = Logros.type.body,
                color = p.textMuted,
                modifier = Modifier.padding(top = 12.dp),
            )
        } else {
            val series = remember(points) {
                val firstMonth = points.first().month.ordinal()
                points.map { point ->
                    val month = point.month.ordinal()
                    val monthlyAverage = point.totalUnlocks.toDouble() / (month - firstMonth + 1).coerceAtLeast(1)
                    TrendPoint(
                        month,
                        point.totalUnlocks,
                        yearMonthShortLabel(point.month),
                        "${yearMonthFullLabel(point.month)} · ${formatThousands(point.totalUnlocks)} acumulados · " +
                            "${formatOneDecimal(monthlyAverage)} logros/mes",
                    )
                }
            }
            InteractiveTrendChart(
                series, "Logros acumulados por mes", p.accentLine,
                modifier = Modifier.padding(top = 8.dp).testTag(CUMULATIVE_CHART_TAG),
            )
        }
    }
}

private fun YearMonth.ordinal(): Long = year * 12L + month

internal data class TrendPoint(val time: Long, val value: Int, val axisLabel: String, val details: String)

@Composable
internal fun InteractiveTrendChart(
    points: List<TrendPoint>,
    label: String,
    color: Color,
    modifier: Modifier = Modifier,
    minimum: Int = 0,
) {
    val p = Logros.palette
    val axisStyle = Logros.type.label.copy(fontSize = 10.sp, lineHeight = 12.sp)
    val plotPadding = 8.dp
    val maximum = points.maxOf { it.value }.coerceAtLeast(minimum + 1)
    val span = points.last().time - points.first().time
    val fractions = remember(points) {
        points.map { if (span == 0L) 0.5f else (it.time - points.first().time).toFloat() / span }
    }
    var index by remember(points) { mutableIntStateOf(points.lastIndex) }

    fun move(by: Int): Boolean {
        val next = index + by
        if (next !in points.indices) return false
        index = next
        return true
    }

    Column(
        modifier.fillMaxWidth()
            .bringIntoViewWithHalo()
            .focusGlow(PanelShape, grow = false)
            .onKeyEvent {
                if (it.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (it.key) {
                    Key.DirectionLeft -> move(-1)
                    Key.DirectionRight -> move(1)
                    else -> false
                }
            }
            .focusable()
            .semantics {
                contentDescription = label
                stateDescription = points[index].details
                customActions = buildList {
                    if (index > 0) add(CustomAccessibilityAction("Punto anterior") { move(-1) })
                    if (index < points.lastIndex) add(CustomAccessibilityAction("Punto siguiente") { move(1) })
                }
            },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(points[index].details, style = Logros.type.label, color = color)
        Row(Modifier.fillMaxWidth().height(132.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Column(
                Modifier.fillMaxHeight().widthIn(min = 32.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
            ) {
                Text(formatThousands(maximum), style = axisStyle, color = p.textMuted, textAlign = TextAlign.End)
                Text(formatThousands(minimum), style = axisStyle, color = p.textMuted, textAlign = TextAlign.End)
            }
            Canvas(
                Modifier.weight(1f).fillMaxSize()
                    .pointerInput(points) {
                        detectTapGestures { tap ->
                            val pad = plotPadding.toPx()
                            val tapped = ((tap.x - pad) / (size.width - 2 * pad).coerceAtLeast(1f)).coerceIn(0f, 1f)
                            index = fractions.indices.reversed().minBy { abs(fractions[it] - tapped) }
                        }
                    },
            ) {
                val pad = plotPadding.toPx()
                val w = (size.width - 2 * pad).coerceAtLeast(1f)
                val h = (size.height - 2 * pad).coerceAtLeast(1f)
                val bottom = pad + h
                val positions = points.mapIndexed { i, point ->
                    val fraction = ((point.value - minimum).toFloat() / (maximum - minimum)).coerceIn(0f, 1f)
                    Offset(pad + fractions[i] * w, bottom - fraction * h)
                }
                for (y in listOf(pad, pad + h / 2, bottom)) {
                    drawLine(p.track, Offset(pad, y), Offset(pad + w, y), 1.dp.toPx())
                }
                val stroke = Path().apply {
                    moveTo(positions.first().x, positions.first().y)
                    for (point in positions.drop(1)) lineTo(point.x, point.y)
                }
                val area = Path().apply {
                    addPath(stroke)
                    lineTo(positions.last().x, bottom)
                    lineTo(positions.first().x, bottom)
                    close()
                }
                drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = 0.25f), Color.Transparent), pad, bottom))
                drawPath(stroke, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                val active = positions[index]
                drawLine(color.copy(alpha = 0.6f), Offset(active.x, pad), Offset(active.x, bottom), 1.dp.toPx())
                drawCircle(p.surfaceRaised, 6.dp.toPx(), active)
                drawCircle(color, 4.dp.toPx(), active)
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 36.dp, end = plotPadding),
            horizontalArrangement = if (span == 0L) Arrangement.Center else Arrangement.SpaceBetween,
        ) {
            Text(points.first().axisLabel, style = axisStyle, color = p.textMuted)
            if (span != 0L) Text(points.last().axisLabel, style = axisStyle, color = p.textMuted)
        }
    }
}
