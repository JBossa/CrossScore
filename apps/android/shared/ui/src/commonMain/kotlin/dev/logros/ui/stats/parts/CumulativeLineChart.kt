package dev.logros.ui.stats.parts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.logros.core.metrics.CumulativePoint
import dev.logros.core.metrics.CumulativeUnlockPoint
import dev.logros.core.metrics.YearMonth
import dev.logros.ui.components.ChartAxisLabels
import dev.logros.ui.components.ChartPanTrack
import dev.logros.ui.components.ChartViewport
import dev.logros.ui.components.ChartZoomBadge
import dev.logros.ui.components.chartZoomAndPan
import dev.logros.ui.components.formatTimestampAxisLabels
import dev.logros.ui.components.formatYearMonthAxisLabels
import dev.logros.ui.components.isSubTwoDayWindow
import dev.logros.ui.components.nearestChartPointIndex
import dev.logros.ui.components.projectChartSeries
import dev.logros.ui.design.GlassPanel
import dev.logros.ui.design.bringIntoViewWithHalo
import dev.logros.ui.design.focusGlow
import dev.logros.ui.games.formatAxisDate
import dev.logros.ui.games.formatOneDecimal
import dev.logros.ui.games.formatThousands
import dev.logros.ui.games.formatUnlockTime
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PanelShape
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

internal const val CUMULATIVE_CHART_TAG = "stats-cumulative-chart"

@Composable
fun CumulativeLineChartCard(
    points: List<CumulativePoint>,
    undatedUnlocks: Int = 0,
    modifier: Modifier = Modifier,
    timeline: List<CumulativeUnlockPoint> = emptyList(),
    zone: TimeZone = TimeZone.currentSystemDefault(),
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
        if (timeline.isNotEmpty()) {
            val firstMs = timeline.first().at.toEpochMilliseconds()
            val series = remember(timeline, zone) {
                timeline.map { point ->
                    val atMs = point.at.toEpochMilliseconds()
                    val days = ((atMs - firstMs) / 86_400_000.0).coerceAtLeast(1.0)
                    TrendPoint(
                        atMs,
                        point.totalUnlocks,
                        formatAxisDate(point.at, zone, includeYear = true),
                        "${formatUnlockTime(point.at, zone)} · ${formatThousands(point.totalUnlocks)} acumulados · " +
                            "${formatOneDecimal(point.totalUnlocks / days)} logros/día",
                    )
                }
            }
            InteractiveTrendChart(
                series,
                "Logros acumulados por fecha y hora",
                p.accentLine,
                modifier = Modifier.padding(top = 8.dp).testTag(CUMULATIVE_CHART_TAG),
                axisLabelsFor = { times, vp ->
                    formatTimestampAxisLabels(times, vp, zone, forceIncludeYear = false, showMid = true)
                },
                isSubTwoDay = ::isSubTwoDayWindow,
                isTimestamp = true,
            )
        } else if (points.isEmpty()) {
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
                series,
                "Logros acumulados por mes",
                p.accentLine,
                modifier = Modifier.padding(top = 8.dp).testTag(CUMULATIVE_CHART_TAG),
                axisLabelsFor = ::formatYearMonthAxisLabels,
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
    axisLabelsFor: ((List<Long>, ChartViewport) -> ChartAxisLabels)? = null,
    detailFor: ((TrendPoint, Boolean) -> String)? = null,
    isSubTwoDay: ((List<Long>, ChartViewport) -> Boolean)? = null,
    isTimestamp: Boolean = false,
) {
    val p = Logros.palette
    val axisStyle = Logros.type.label.copy(fontSize = 10.sp, lineHeight = 12.sp)
    val plotPadding = 8.dp
    val maximum = points.maxOf { it.value }.coerceAtLeast(minimum + 1)
    val times = remember(points) { points.map { it.time } }
    val values = remember(points) { points.map { it.value } }
    val span = times.last() - times.first()
    val minZoom = remember(times) { ChartViewport.minZoomFor(times.size) }
    val maxZoom = remember(times, isTimestamp) {
        if (isTimestamp) ChartViewport.maxZoomForTimestamps(times.size, span)
        else ChartViewport.maxZoomFor(times.size, span)
    }
    var viewport by remember(points) { mutableStateOf(ChartViewport.Full) }
    var index by remember(points) { mutableIntStateOf(points.lastIndex) }

    val projection = projectChartSeries(times, values, minimum, maximum, viewport)
    val showTime = isSubTwoDay?.invoke(times, viewport) == true
    val activeDetails = detailFor?.invoke(points[index], showTime) ?: points[index].details

    fun anchorInView(): Double {
        val nx = projection.normalizedX.getOrNull(index) ?: return 0.5
        return if (nx in viewport.start..viewport.end && viewport.span > 0.0) {
            ((nx - viewport.start) / viewport.span).coerceIn(0.0, 1.0)
        } else {
            0.5
        }
    }

    fun move(by: Int): Boolean {
        val next = index + by
        if (next !in points.indices) return false
        index = next
        projection.normalizedX.getOrNull(next)?.let { nx ->
            viewport = viewport.ensureVisible(nx)
        }
        return true
    }

    val axisLabels = axisLabelsFor?.invoke(times, viewport) ?: ChartAxisLabels(
        start = if (span == 0L) "" else points.first().axisLabel,
        mid = if (span == 0L) points.first().axisLabel else "",
        end = if (span == 0L) "" else points.last().axisLabel,
    )

    Column(
        modifier.fillMaxWidth()
            .bringIntoViewWithHalo()
            .focusGlow(PanelShape, grow = false)
            .onKeyEvent {
                if (it.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (it.key) {
                    Key.DirectionLeft -> move(-1)
                    Key.DirectionRight -> move(1)
                    Key.Plus, Key.Equals, Key.NumPadAdd -> {
                        if (viewport.canZoomIn(maxZoom)) {
                            viewport = viewport.zoomInStep(maxZoom, anchorInView(), minZoom)
                            true
                        } else false
                    }
                    Key.Minus, Key.NumPadSubtract -> {
                        if (viewport.canZoomOut(minZoom)) {
                            viewport = viewport.zoomOutStep(anchorInView(), minZoom, maxZoom)
                            true
                        } else false
                    }
                    Key.Zero, Key.NumPad0 -> {
                        if (viewport.isZoomed) {
                            viewport = ChartViewport.Full
                            true
                        } else false
                    }
                    else -> false
                }
            }
            .focusable()
            .semantics {
                contentDescription = label
                stateDescription = activeDetails
                customActions = buildList {
                    if (index > 0) add(CustomAccessibilityAction("Punto anterior") { move(-1) })
                    if (index < points.lastIndex) add(CustomAccessibilityAction("Punto siguiente") { move(1) })
                }
            },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(activeDetails, style = Logros.type.label, color = color)
        Row(Modifier.fillMaxWidth().height(132.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Column(
                Modifier.fillMaxHeight().widthIn(min = 32.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
            ) {
                Text(formatThousands(projection.maxY), style = axisStyle, color = p.textMuted, textAlign = TextAlign.End)
                Text(formatThousands(projection.minY), style = axisStyle, color = p.textMuted, textAlign = TextAlign.End)
            }
            Box(Modifier.weight(1f).fillMaxSize()) {
                Canvas(
                    Modifier.fillMaxSize()
                        .chartZoomAndPan(
                            key = points,
                            viewport = viewport,
                            minZoom = minZoom,
                            maxZoom = maxZoom,
                            plotPadding = plotPadding,
                            onViewportChange = { viewport = it },
                            onTap = { tap, padPx, plotWidthPx ->
                                val tapped = ((tap.x - padPx) / plotWidthPx).coerceIn(0f, 1f).toDouble()
                                nearestChartPointIndex(projection.normalizedX, viewport, tapped)?.let { index = it }
                            },
                        ),
                ) {
                    val pad = plotPadding.toPx()
                    val w = (size.width - 2 * pad).coerceAtLeast(1f)
                    val h = (size.height - 2 * pad).coerceAtLeast(1f)
                    val bottom = pad + h
                    val minY = projection.minY
                    val ySpan = (projection.maxY - minY).coerceAtLeast(1).toFloat()

                    for (y in listOf(pad, pad + h / 2, bottom)) {
                        drawLine(p.track, Offset(pad, y), Offset(pad + w, y), 1.dp.toPx())
                    }

                    val vertices = projection.vertices
                    if (vertices.isEmpty()) return@Canvas

                    fun at(viewX: Float, value: Double): Offset {
                        val fraction = ((value - minY).toFloat() / ySpan).coerceIn(0f, 1f)
                        return Offset(pad + viewX * w, bottom - fraction * h)
                    }

                    val offsets = vertices.map { at(it.viewX, it.value) }
                    if (offsets.size >= 2) {
                        val stroke = Path().apply {
                            moveTo(offsets.first().x, offsets.first().y)
                            for (pt in offsets.drop(1)) lineTo(pt.x, pt.y)
                        }
                        val area = Path().apply {
                            addPath(stroke)
                            lineTo(offsets.last().x, bottom)
                            lineTo(offsets.first().x, bottom)
                            close()
                        }
                        drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = 0.25f), Color.Transparent), pad, bottom))
                        drawPath(stroke, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }

                    projection.normalizedX.getOrNull(index)?.let { nx ->
                        if (nx >= viewport.start - 1e-9 && nx <= viewport.end + 1e-9) {
                            val activeViewX = ((nx - viewport.start) / viewport.span).coerceIn(0.0, 1.0).toFloat()
                            val active = at(activeViewX, points[index].value.toDouble())
                            drawLine(color.copy(alpha = 0.6f), Offset(active.x, pad), Offset(active.x, bottom), 1.dp.toPx())
                            drawCircle(p.surfaceRaised, 6.dp.toPx(), active)
                            drawCircle(color, 4.dp.toPx(), active)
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
                color = color,
                onViewportChange = { viewport = it },
                modifier = Modifier.padding(start = 36.dp, end = plotPadding),
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 36.dp, end = plotPadding),
            horizontalArrangement = if (axisLabels.start.isEmpty() && axisLabels.end.isEmpty()) {
                Arrangement.Center
            } else {
                Arrangement.SpaceBetween
            },
        ) {
            if (axisLabels.start.isNotEmpty()) {
                Text(axisLabels.start, style = axisStyle, color = p.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (axisLabels.mid.isNotEmpty()) {
                Text(
                    axisLabels.mid,
                    style = axisStyle,
                    color = p.textMuted.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (axisLabels.end.isNotEmpty()) {
                Text(axisLabels.end, style = axisStyle, color = p.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
