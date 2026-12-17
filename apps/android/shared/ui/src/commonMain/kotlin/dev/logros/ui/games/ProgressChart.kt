package dev.logros.ui.games

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.logros.ui.components.ChartPanTrack
import dev.logros.ui.components.ChartViewport
import dev.logros.ui.components.ChartZoomBadge
import dev.logros.ui.components.chartZoomAndPan
import dev.logros.ui.components.formatTimestampAxisLabels
import dev.logros.ui.components.isSubTwoDayWindow
import dev.logros.ui.components.nearestChartPointIndex
import dev.logros.ui.components.projectChartSeries
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PillShape
import kotlinx.datetime.TimeZone

val ChartEndColor = Color(0xFF9FD3FF)

/**
 * Posiciones normalizadas (0..1) de cada punto: x por tiempo, y por acumulado respecto a [maxY] (0 abajo, 1 arriba).
 * Si todos caen en el mismo instante se reparten por orden. Con 1 punto se dibuja en el centro.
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
 * líneas guía horizontales, área degradada bajo la curva, punto final destacado y zoom por pellizco y desplazamiento.
 */
@Composable
fun ProgressChart(
    points: List<ChartPoint>,
    modifier: Modifier = Modifier,
    maxY: Int? = null,
    startLabel: String? = null,
    midLabel: String? = null,
    endLabel: String? = null,
    zone: TimeZone = TimeZone.currentSystemDefault(),
) {
    val p = Logros.palette
    val ceiling = (maxY ?: points.maxOfOrNull { it.cumulative } ?: 1)
        .coerceAtLeast(points.maxOfOrNull { it.cumulative } ?: 1)
        .coerceAtLeast(1)
    val times = remember(points) { points.map { it.at.toEpochMilliseconds() } }
    val values = remember(points) { points.map { it.cumulative } }
    val minZoom = remember(times) { ChartViewport.minZoomFor(times.size) }
    val maxZoom = remember(times) {
        ChartViewport.maxZoomForTimestamps(times.size, if (times.size >= 2) times.last() - times.first() else 0L)
    }
    var viewport by remember(points) { mutableStateOf(ChartViewport.Full) }
    var selectedIndex by remember(points) { mutableStateOf<Int?>(null) }
    val projection = projectChartSeries(times, values, 0, ceiling, viewport)

    val line = p.accentLine
    val axisStyle = Logros.type.label.copy(fontSize = 10.sp, lineHeight = 12.sp)
    val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
    val minY = projection.minY
    val topY = projection.maxY
    val midY = minY + (topY - minY) / 2
    val plotPad = 6.dp

    val useDynamicAxis = viewport.isZoomed || (startLabel == null && endLabel == null) || isSubTwoDayWindow(times, viewport)
    val dynamicAxis = if (useDynamicAxis) {
        formatTimestampAxisLabels(times, viewport, zone, forceIncludeYear = false, showMid = true)
    } else {
        null
    }
    val displayStart = dynamicAxis?.start ?: startLabel
    val displayMid = dynamicAxis?.mid?.takeIf { it.isNotEmpty() } ?: if (!useDynamicAxis) midLabel else null
    val displayEnd = dynamicAxis?.end?.takeIf { it.isNotEmpty() } ?: if (!useDynamicAxis) endLabel else null

    Column(
        modifier.onKeyEvent {
            if (it.type != KeyEventType.KeyDown) return@onKeyEvent false
            when (it.key) {
                Key.Plus, Key.Equals, Key.NumPadAdd -> {
                    if (viewport.canZoomIn(maxZoom)) {
                        viewport = viewport.zoomInStep(maxZoom, minZoom = minZoom)
                        true
                    } else false
                }
                Key.Minus, Key.NumPadSubtract -> {
                    if (viewport.canZoomOut(minZoom)) {
                        viewport = viewport.zoomOutStep(minZoom = minZoom, maxZoom = maxZoom)
                        true
                    } else false
                }
                Key.Zero, Key.NumPad0 -> {
                    if (viewport.isZoomed) {
                        viewport = ChartViewport.Full
                        true
                    } else false
                }
                Key.DirectionLeft -> {
                    if (viewport.isZoomed) {
                        viewport = viewport.panByFraction(-0.2)
                        true
                    } else false
                }
                Key.DirectionRight -> {
                    if (viewport.isZoomed) {
                        viewport = viewport.panByFraction(0.2)
                        true
                    } else false
                }
                else -> false
            }
        },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                Modifier.fillMaxHeight().width(34.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
            ) {
                Text(formatThousands(topY), style = axisStyle, color = p.textMuted, textAlign = TextAlign.End)
                if (midY > minY && midY < topY) {
                    Text(formatThousands(midY), style = axisStyle, color = p.textMuted.copy(alpha = 0.75f), textAlign = TextAlign.End)
                }
                Text(formatThousands(minY), style = axisStyle, color = p.textMuted, textAlign = TextAlign.End)
            }
            Box(Modifier.weight(1f).fillMaxSize()) {
                Canvas(
                    Modifier
                        .fillMaxSize()
                        .chartZoomAndPan(
                            key = points,
                            viewport = viewport,
                            minZoom = minZoom,
                            maxZoom = maxZoom,
                            plotPadding = plotPad,
                            onViewportChange = { viewport = it },
                            onTap = { tap, padPx, plotWidthPx ->
                                val tapped = ((tap.x - padPx) / plotWidthPx).coerceIn(0f, 1f).toDouble()
                                val hit = nearestChartPointIndex(projection.normalizedX, viewport, tapped)
                                selectedIndex = if (hit == selectedIndex) null else hit
                            },
                        ),
                ) {
                    val padX = plotPad.toPx()
                    val padY = plotPad.toPx()
                    val w = (size.width - 2 * padX).coerceAtLeast(1f)
                    val h = (size.height - 2 * padY).coerceAtLeast(1f)
                    val ySpan = (topY - minY).coerceAtLeast(1).toFloat()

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

                    val vertices = projection.vertices
                    if (vertices.isEmpty()) return@Canvas

                    fun at(viewX: Float, value: Double): Offset {
                        val normY = ((value - minY).toFloat() / ySpan).coerceIn(0f, 1f)
                        return Offset(padX + viewX * w, padY + (1f - normY) * h)
                    }

                    if (vertices.size >= 2) {
                        val strokePath = Path()
                        val fillPath = Path()
                        vertices.forEachIndexed { i, v ->
                            val o = at(v.viewX, v.value)
                            if (i == 0) {
                                strokePath.moveTo(o.x, o.y)
                                fillPath.moveTo(o.x, padY + h)
                                fillPath.lineTo(o.x, o.y)
                            } else {
                                strokePath.lineTo(o.x, o.y)
                                fillPath.lineTo(o.x, o.y)
                            }
                        }
                        val lastVertexOffset = at(vertices.last().viewX, vertices.last().value)
                        fillPath.lineTo(lastVertexOffset.x, padY + h)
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
                        projection.lastPointViewX?.let { endX ->
                            drawCircle(ChartEndColor, radius = 4.dp.toPx(), center = at(endX, points.last().cumulative.toDouble()))
                        }
                    } else {
                        drawCircle(ChartEndColor, radius = 4.5.dp.toPx(), center = at(vertices.first().viewX, vertices.first().value))
                    }
                    selectedIndex?.let { idx ->
                        val nx = projection.normalizedX.getOrNull(idx)
                        if (nx != null && nx >= viewport.start - 1e-9 && nx <= viewport.end + 1e-9) {
                            val activeViewX = ((nx - viewport.start) / viewport.span).coerceIn(0.0, 1.0).toFloat()
                            val active = at(activeViewX, points[idx].cumulative.toDouble())
                            drawLine(line.copy(alpha = 0.65f), Offset(active.x, padY), Offset(active.x, padY + h), 1.dp.toPx())
                            drawCircle(p.surfaceRaised, 5.5.dp.toPx(), active)
                            drawCircle(ChartEndColor, 3.8.dp.toPx(), active)
                        }
                    }
                }
                selectedIndex?.let { idx ->
                    val pt = points.getOrNull(idx)
                    if (pt != null) {
                        Box(
                            Modifier
                                .align(Alignment.TopStart)
                                .padding(top = 4.dp, start = 8.dp, end = 52.dp)
                                .background(p.surface.copy(alpha = 0.9f), PillShape)
                                .border(1.dp, p.border, PillShape)
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text(
                                "${formatUnlockTime(pt.at, zone)} · ${formatThousands(pt.cumulative)} desbloqueados",
                                style = axisStyle,
                                color = p.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                ChartZoomBadge(
                    viewport = viewport,
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 8.dp),
                )
            }
        }
        if (viewport.isZoomedIn) {
            ChartPanTrack(
                viewport = viewport,
                color = line,
                onViewportChange = { viewport = it },
                modifier = Modifier.padding(start = 42.dp, end = plotPad),
            )
        }
        if (!displayStart.isNullOrEmpty() || !displayMid.isNullOrEmpty() || !displayEnd.isNullOrEmpty()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 42.dp, end = plotPad),
                horizontalArrangement = if (displayStart.isNullOrEmpty() && displayEnd.isNullOrEmpty()) {
                    Arrangement.Center
                } else {
                    Arrangement.SpaceBetween
                },
            ) {
                if (!displayStart.isNullOrEmpty()) {
                    Text(displayStart, style = axisStyle, color = p.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (!displayMid.isNullOrEmpty()) {
                    Text(
                        displayMid,
                        style = axisStyle,
                        color = p.textMuted.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!displayEnd.isNullOrEmpty()) {
                    Text(displayEnd, style = axisStyle, color = p.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
