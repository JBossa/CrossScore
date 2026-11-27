package dev.logros.ui.games

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import dev.logros.ui.theme.Logros

val ChartEndColor = Color(0xFF9FD3FF)

/**
 * Posiciones normalizadas (0..1) de cada punto: x por tiempo, y por acumulado (0 abajo, 1 arriba).
 * Si todos caen en el mismo instante se reparten por orden. Con menos de 2 puntos no hay gráfica.
 */
internal fun chartPositions(points: List<ChartPoint>): List<Pair<Float, Float>> {
    if (points.size < 2) return emptyList()
    val t0 = points.first().at.toEpochMilliseconds()
    val span = points.last().at.toEpochMilliseconds() - t0
    val maxY = points.maxOf { it.cumulative }.coerceAtLeast(1)
    return points.mapIndexed { i, p ->
        val x = if (span > 0) (p.at.toEpochMilliseconds() - t0).toFloat() / span else i.toFloat() / points.lastIndex
        x to p.cumulative.toFloat() / maxY
    }
}

/** Avance acumulado de logros en el tiempo: línea de 2 dp en el acento y punto final destacado. */
@Composable
fun ProgressChart(points: List<ChartPoint>, modifier: Modifier = Modifier) {
    val positions = chartPositions(points)
    val line = Logros.palette.accentLine
    Canvas(modifier) {
        if (positions.isEmpty()) return@Canvas
        val pad = 6.dp.toPx()
        val w = size.width - 2 * pad
        val h = size.height - 2 * pad
        fun at(p: Pair<Float, Float>) = Offset(pad + p.first * w, pad + (1f - p.second) * h)
        val path = Path()
        positions.forEachIndexed { i, p ->
            val o = at(p)
            if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
        }
        drawPath(
            path, line,
            style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawCircle(ChartEndColor, radius = 4.dp.toPx(), center = at(positions.last()))
    }
}
