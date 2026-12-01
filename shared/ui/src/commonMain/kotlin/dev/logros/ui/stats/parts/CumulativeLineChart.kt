package dev.logros.ui.stats.parts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.logros.core.metrics.CumulativePoint
import dev.logros.ui.design.GlassPanel
import dev.logros.ui.games.ChartEndColor
import dev.logros.ui.games.formatThousands
import dev.logros.ui.theme.Logros

/** Curva de progresión acumulada de desbloqueos a lo largo de los meses con ejes X/Y y relleno degradado. */
@Composable
fun CumulativeLineChartCard(
    points: List<CumulativePoint>,
    undatedUnlocks: Int = 0,
    modifier: Modifier = Modifier,
) {
    val p = Logros.palette
    val axisStyle = Logros.type.label.copy(fontSize = 10.sp, lineHeight = 12.sp)
    val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
    val maxY = (points.maxOfOrNull { it.totalUnlocks } ?: 0).coerceAtLeast(1)
    val midY = maxY / 2

    GlassPanel(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Progresión acumulada", style = Logros.type.title, color = p.text)
                val note = if (undatedUnlocks > 0) {
                    "Eje Y: logros acumulados · Eje X: mes ($undatedUnlocks sin fecha fuera de la serie)"
                } else {
                    "Eje Y: logros acumulados · Eje X: mes"
                }
                Text(note, style = Logros.type.label, color = p.textMuted)
            }
            points.lastOrNull()?.let { last ->
                Text(formatThousands(last.totalUnlocks), style = Logros.type.title, color = p.accentLine)
            }
        }

        if (points.isEmpty()) {
            Text(
                "Sin desbloqueos con fecha para graficar.",
                style = Logros.type.body,
                color = p.textMuted,
                modifier = Modifier.padding(top = 14.dp),
            )
            return@GlassPanel
        }

        Column(Modifier.fillMaxWidth().padding(top = 12.dp).height(164.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(
                    Modifier.fillMaxHeight().width(42.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End,
                ) {
                    Text(formatThousands(maxY), style = axisStyle, color = p.textMuted, textAlign = TextAlign.End)
                    if (midY > 0 && midY < maxY) {
                        Text(formatThousands(midY), style = axisStyle, color = p.textMuted.copy(alpha = 0.75f), textAlign = TextAlign.End)
                    }
                    Text("0", style = axisStyle, color = p.textMuted, textAlign = TextAlign.End)
                }
                Canvas(Modifier.weight(1f).fillMaxSize()) {
                    val padX = 6.dp.toPx()
                    val padY = 6.dp.toPx()
                    val w = (size.width - 2 * padX).coerceAtLeast(1f)
                    val h = (size.height - 2 * padY).coerceAtLeast(1f)
                    val gridStroke = 1.dp.toPx()
                    drawLine(p.border.copy(alpha = 0.45f), Offset(padX, padY), Offset(padX + w, padY), gridStroke, pathEffect = dash)
                    drawLine(p.border.copy(alpha = 0.35f), Offset(padX, padY + h * 0.5f), Offset(padX + w, padY + h * 0.5f), gridStroke, pathEffect = dash)
                    drawLine(p.border.copy(alpha = 0.7f), Offset(padX, padY + h), Offset(padX + w, padY + h), gridStroke)
                    drawLine(p.border.copy(alpha = 0.5f), Offset(padX, padY), Offset(padX, padY + h), gridStroke)

                    if (points.size == 1) {
                        val o = Offset(padX + w * 0.5f, padY + (1f - points[0].totalUnlocks.toFloat() / maxY) * h)
                        drawCircle(ChartEndColor, radius = 4.5.dp.toPx(), center = o)
                        return@Canvas
                    }
                    val strokePath = Path()
                    val fillPath = Path()
                    points.forEachIndexed { i, pt ->
                        val x = padX + (i.toFloat() / points.lastIndex) * w
                        val y = padY + (1f - (pt.totalUnlocks.toFloat() / maxY).coerceIn(0f, 1f)) * h
                        if (i == 0) {
                            strokePath.moveTo(x, y)
                            fillPath.moveTo(x, padY + h)
                            fillPath.lineTo(x, y)
                        } else {
                            strokePath.lineTo(x, y)
                            fillPath.lineTo(x, y)
                        }
                    }
                    val lastX = padX + w
                    val lastY = padY + (1f - (points.last().totalUnlocks.toFloat() / maxY).coerceIn(0f, 1f)) * h
                    fillPath.lineTo(lastX, padY + h)
                    fillPath.close()
                    drawPath(
                        fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(p.accentLine.copy(alpha = 0.28f), p.accentLine.copy(alpha = 0.02f)),
                            startY = padY,
                            endY = padY + h,
                        ),
                    )
                    drawPath(
                        strokePath,
                        color = p.accentLine,
                        style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                    drawCircle(ChartEndColor, radius = 4.dp.toPx(), center = Offset(lastX, lastY))
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(start = 50.dp, end = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(yearMonthShortLabel(points.first().month), style = axisStyle, color = p.textMuted)
                if (points.size >= 3) {
                    Text(yearMonthShortLabel(points[points.size / 2].month), style = axisStyle, color = p.textMuted)
                }
                if (points.size >= 2) {
                    Text(yearMonthShortLabel(points.last().month), style = axisStyle, color = p.textMuted)
                }
            }
        }
    }
}
