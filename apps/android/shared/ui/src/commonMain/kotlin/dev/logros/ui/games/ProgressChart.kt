package dev.logros.ui.games

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.logros.ui.theme.Logros

val ChartEndColor = Color(0xFF9FD3FF)

/**
 * Posiciones normalizadas (0..1) de cada punto: x por tiempo, y por acumulado respecto a [maxY] (0 abajo, 1 arriba).
 * Si todos caen en el mismo instante se reparten por orden. Con 1 punto se dibuja en el extremo derecho.
 */
internal fun chartPositions(points: List<ChartPoint>, maxY: Int? = null): List<Pair<Float, Float>> {
    if (points.isEmpty()) return emptyList()
    val ceiling = (maxY ?: points.maxOf { it.cumulative }).coerceAtLeast(points.maxOf { it.cumulative }).coerceAtLeast(1)
    if (points.size == 1) return listOf(0.5f to (points.first().cumulative.toFloat() / ceiling))
    val t0 = points.first().at.toEpochMilliseconds()
    val span = points.last().at.toEpochMilliseconds() - t0
    return points.mapIndexed { i, p ->
        val x = if (span > 0) (p.at.toEpochMilliseconds() - t0).toFloat() / span else i.toFloat() / points.lastIndex
        x to (p.cumulative.toFloat() / ceiling).coerceIn(0f, 1f)
    }
}

/**
 * Avance acumulado de logros en el tiempo con ejes etiquetados (eje Y: logros acumulados; eje X: fechas),
 * líneas guía horizontales, área degradada bajo la curva y punto final destacado.
 */
@Composable
fun ProgressChart(
    points: List<ChartPoint>,
    modifier: Modifier = Modifier,
    maxY: Int? = null,
    startLabel: String? = null,
    midLabel: String? = null,
    endLabel: String? = null,
) {
    val p = Logros.palette
    val ceiling = (maxY ?: points.maxOfOrNull { it.cumulative } ?: 1)
        .coerceAtLeast(points.maxOfOrNull { it.cumulative } ?: 1)
        .coerceAtLeast(1)
    val positions = chartPositions(points, ceiling)
    val line = p.accentLine
    val axisStyle = Logros.type.label.copy(fontSize = 10.sp, lineHeight = 12.sp)
    val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
    val midY = ceiling / 2

    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                Modifier.fillMaxHeight().width(34.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
            ) {
                Text("$ceiling", style = axisStyle, color = p.textMuted, textAlign = TextAlign.End)
                if (midY > 0 && midY < ceiling) {
                    Text("$midY", style = axisStyle, color = p.textMuted.copy(alpha = 0.75f), textAlign = TextAlign.End)
                }
                Text("0", style = axisStyle, color = p.textMuted, textAlign = TextAlign.End)
            }
            Canvas(Modifier.weight(1f).fillMaxSize()) {
                val padX = 6.dp.toPx()
                val padY = 6.dp.toPx()
                val w = (size.width - 2 * padX).coerceAtLeast(1f)
                val h = (size.height - 2 * padY).coerceAtLeast(1f)

                // Rejilla horizontal (100%, 50%, 0%) y eje vertical izquierdo.
                val gridStroke = 1.dp.toPx()
                drawLine(p.border.copy(alpha = 0.5f), Offset(padX, padY), Offset(padX + w, padY), gridStroke, pathEffect = dash)
                drawLine(
                    p.border.copy(alpha = 0.35f),
                    Offset(padX, padY + h * 0.5f),
                    Offset(padX + w, padY + h * 0.5f),
                    gridStroke,
                    pathEffect = dash,
                )
                drawLine(p.border.copy(alpha = 0.7f), Offset(padX, padY + h), Offset(padX + w, padY + h), gridStroke)
                drawLine(p.border.copy(alpha = 0.55f), Offset(padX, padY), Offset(padX, padY + h), gridStroke)

                if (positions.isEmpty()) return@Canvas
                fun at(pt: Pair<Float, Float>) = Offset(padX + pt.first * w, padY + (1f - pt.second) * h)

                if (positions.size >= 2) {
                    val strokePath = Path()
                    val fillPath = Path()
                    positions.forEachIndexed { i, pt ->
                        val o = at(pt)
                        if (i == 0) {
                            strokePath.moveTo(o.x, o.y)
                            fillPath.moveTo(o.x, padY + h)
                            fillPath.lineTo(o.x, o.y)
                        } else {
                            strokePath.lineTo(o.x, o.y)
                            fillPath.lineTo(o.x, o.y)
                        }
                    }
                    val lastOffset = at(positions.last())
                    fillPath.lineTo(lastOffset.x, padY + h)
                    fillPath.close()
                    drawPath(
                        fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(line.copy(alpha = 0.28f), line.copy(alpha = 0.02f)),
                            startY = padY,
                            endY = padY + h,
                        ),
                    )
                    drawPath(
                        strokePath,
                        line,
                        style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                    drawCircle(ChartEndColor, radius = 4.dp.toPx(), center = lastOffset)
                } else {
                    drawCircle(ChartEndColor, radius = 4.5.dp.toPx(), center = at(positions.first()))
                }
            }
        }
        if (startLabel != null) {
            Row(
                Modifier.fillMaxWidth().padding(start = 42.dp, end = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(startLabel, style = axisStyle, color = p.textMuted)
                if (midLabel != null) {
                    Text(midLabel, style = axisStyle, color = p.textMuted.copy(alpha = 0.8f))
                }
                if (endLabel != null) {
                    Text(endLabel, style = axisStyle, color = p.textMuted)
                }
            }
        }
    }
}
