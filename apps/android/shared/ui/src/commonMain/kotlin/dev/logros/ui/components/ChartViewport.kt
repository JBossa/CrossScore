package dev.logros.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.logros.ui.games.formatAxisDate
import dev.logros.ui.games.formatOneDecimal
import dev.logros.ui.games.formatYearMonthShort
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PillShape
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.time.Instant

private const val VIEWPORT_EPSILON = 1e-6
private const val STEP_TOLERANCE = 1.05
private const val ONE_SNAP_TOLERANCE = 0.03
private const val SUB_TWO_DAY_WINDOW_MS = 48L * 60 * 60 * 1000
private val ZOOM_STEPS = doubleArrayOf(0.2, 0.5, 1.0, 2.0, 4.0, 8.0, 16.0, 32.0, 64.0, 128.0, 256.0)

internal data class ChartViewport(val start: Double = 0.0, val end: Double = 1.0) {
    val span: Double get() = end - start
    val zoom: Double get() = if (span > 0.0) 1.0 / span else 1.0
    val isZoomedIn: Boolean get() = span < 1.0 - VIEWPORT_EPSILON
    val isZoomedOut: Boolean get() = span > 1.0 + VIEWPORT_EPSILON
    val isZoomed: Boolean get() = abs(span - 1.0) > VIEWPORT_EPSILON

    fun canZoomIn(maxZoom: Double): Boolean = maxZoom > 1.0 + VIEWPORT_EPSILON && zoom < maxZoom - 1e-3
    fun canZoomOut(minZoom: Double = DEFAULT_MIN_ZOOM): Boolean =
        zoom > minZoom.coerceIn(DEFAULT_MIN_ZOOM, 1.0) + 1e-3

    fun zoomInStep(maxZoom: Double, anchorInView: Double = 0.5, minZoom: Double = DEFAULT_MIN_ZOOM): ChartViewport {
        if (!canZoomIn(maxZoom)) return this
        val target = ZOOM_STEPS.firstOrNull { it > zoom * STEP_TOLERANCE }?.let { min(it, maxZoom) } ?: maxZoom
        return zoomTo(target, maxZoom, anchorInView, minZoom)
    }

    fun zoomOutStep(
        anchorInView: Double = 0.5,
        minZoom: Double = DEFAULT_MIN_ZOOM,
        maxZoom: Double = ZOOM_STEPS.last(),
    ): ChartViewport {
        val lo = minZoom.coerceIn(DEFAULT_MIN_ZOOM, 1.0)
        if (!canZoomOut(lo)) return this
        val target = ZOOM_STEPS.lastOrNull { it < zoom / STEP_TOLERANCE }?.let { max(it, lo) } ?: lo
        return zoomTo(target, maxZoom, anchorInView, lo)
    }

    fun zoomByFactor(
        factor: Double,
        maxZoom: Double,
        anchorInView: Double = 0.5,
        minZoom: Double = DEFAULT_MIN_ZOOM,
    ): ChartViewport {
        val lo = minZoom.coerceIn(DEFAULT_MIN_ZOOM, 1.0)
        val hi = max(1.0, maxZoom)
        if (hi <= lo + VIEWPORT_EPSILON || factor <= 0.0 || factor.isNaN() || factor.isInfinite()) return this
        val target = (zoom * factor).coerceIn(lo, hi)
        val crossingToOne =
            (zoom > 1.0 + VIEWPORT_EPSILON && factor < 1.0 && target in (1.0 - ONE_SNAP_TOLERANCE)..(1.0 + ONE_SNAP_TOLERANCE)) ||
                (zoom < 1.0 - VIEWPORT_EPSILON && factor > 1.0 && target in (1.0 - ONE_SNAP_TOLERANCE)..(1.0 + ONE_SNAP_TOLERANCE))
        return if (crossingToOne) Full else zoomTo(target, hi, anchorInView, lo)
    }

    fun zoomTo(
        targetZoom: Double,
        maxZoom: Double,
        anchorInView: Double = 0.5,
        minZoom: Double = DEFAULT_MIN_ZOOM,
    ): ChartViewport {
        val lo = minZoom.coerceIn(DEFAULT_MIN_ZOOM, 1.0)
        val hi = max(1.0, maxZoom)
        val clampedZoom = targetZoom.coerceIn(lo, hi)
        if (abs(clampedZoom - 1.0) <= VIEWPORT_EPSILON) return Full
        val anchor = anchorInView.coerceIn(0.0, 1.0)
        val domainAnchor = start + anchor * span
        val newSpan = 1.0 / clampedZoom
        val minStart = min(0.0, 1.0 - newSpan)
        val maxStart = max(0.0, 1.0 - newSpan)
        val newStart = (domainAnchor - anchor * newSpan).coerceIn(minStart, maxStart)
        return ChartViewport(newStart, newStart + newSpan)
    }

    fun panByFraction(deltaViewFraction: Double): ChartViewport {
        if (!isZoomed || deltaViewFraction.isNaN() || deltaViewFraction.isInfinite()) {
            return if (isZoomed) this else Full
        }
        return panToStart(start + deltaViewFraction * span)
    }

    fun panToStart(targetStart: Double): ChartViewport {
        if (!isZoomed) return Full
        val minStart = min(0.0, 1.0 - span)
        val maxStart = max(0.0, 1.0 - span)
        val newStart = targetStart.coerceIn(minStart, maxStart)
        return ChartViewport(newStart, newStart + span)
    }

    fun ensureVisible(normalizedX: Double, marginFraction: Double = 0.08): ChartViewport {
        if (!isZoomedIn) return this
        val x = normalizedX.coerceIn(0.0, 1.0)
        val margin = marginFraction.coerceIn(0.0, 0.4) * span
        return when {
            x < start -> panToStart(x - margin)
            x > end -> panToStart(x + margin - span)
            else -> this
        }
    }

    fun formatZoomLabel(): String {
        if (!isZoomed) return "1×"
        if (zoom >= 1.0) {
            val rounded = zoom.roundToInt().toDouble()
            return if (abs(zoom - rounded) < 0.05) "${rounded.toInt()}×" else "${formatOneDecimal(zoom)}×"
        }
        return "${formatOneDecimal(zoom)}×"
    }

    companion object {
        const val DEFAULT_MIN_ZOOM = 0.2
        val Full = ChartViewport(0.0, 1.0)

        fun minZoomFor(pointCount: Int): Double = if (pointCount < 2) 1.0 else DEFAULT_MIN_ZOOM

        fun maxZoomFor(pointCount: Int, timeSpan: Long): Double {
            if (pointCount < 2) return 1.0
            val raw = if (timeSpan > 0L) timeSpan.toDouble() else (pointCount - 1).toDouble()
            return raw.coerceIn(2.0, ZOOM_STEPS.last())
        }
    }
}

internal data class ChartVertex(val viewX: Float, val value: Double)

internal data class VisibleChartPoint(val index: Int, val viewX: Float, val value: Int)

internal data class ChartAxisLabels(val start: String, val mid: String, val end: String)

internal data class ChartProjection(
    val normalizedX: List<Double>,
    val vertices: List<ChartVertex>,
    val visiblePoints: List<VisibleChartPoint>,
    val minY: Int,
    val maxY: Int,
    val lastPointViewX: Float?,
)

internal fun normalizeChartX(times: List<Long>): List<Double> {
    if (times.isEmpty()) return emptyList()
    if (times.size == 1) return listOf(0.5)
    val start = times.first()
    val span = times.last() - start
    return times.mapIndexed { i, t ->
        if (span > 0L) (t - start).toDouble() / span else i.toDouble() / times.lastIndex
    }
}

internal fun projectChartSeries(
    times: List<Long>,
    values: List<Int>,
    fullMinY: Int,
    fullMaxY: Int,
    viewport: ChartViewport,
): ChartProjection {
    if (times.isEmpty() || values.isEmpty()) {
        return ChartProjection(emptyList(), emptyList(), emptyList(), fullMinY, max(fullMinY + 1, fullMaxY), null)
    }
    val eps = 1e-9
    val xs = normalizeChartX(times)
    val fullCeiling = max(fullMinY + 1, max(fullMaxY, values.max()))
    if (times.size == 1) {
        return ChartProjection(
            xs,
            listOf(ChartVertex(0.5f, values.first().toDouble())),
            listOf(VisibleChartPoint(0, 0.5f, values.first())),
            fullMinY,
            fullCeiling,
            0.5f,
        )
    }

    val visiblePoints = buildList {
        for (i in times.indices) {
            if (xs[i] >= viewport.start - eps && xs[i] <= viewport.end + eps) {
                val vx = ((xs[i] - viewport.start) / viewport.span).coerceIn(0.0, 1.0).toFloat()
                add(VisibleChartPoint(i, vx, values[i]))
            }
        }
    }

    val vertices = buildList {
        val needsLeft = visiblePoints.isEmpty() || xs[visiblePoints.first().index] > viewport.start + eps
        if (needsLeft && viewport.start >= xs.first() - eps) {
            add(ChartVertex(0f, interpolateValueAt(values, xs, viewport.start)))
        }
        visiblePoints.forEach { add(ChartVertex(it.viewX, it.value.toDouble())) }
        val needsRight = visiblePoints.isEmpty() || xs[visiblePoints.last().index] < viewport.end - eps
        if (needsRight && viewport.end <= xs.last() + eps) {
            add(ChartVertex(1f, interpolateValueAt(values, xs, viewport.end)))
        }
    }

    val lastPointViewX = if (xs.last() >= viewport.start - eps && xs.last() <= viewport.end + eps) {
        ((xs.last() - viewport.start) / viewport.span).coerceIn(0.0, 1.0).toFloat()
    } else {
        null
    }

    // El zoom amplía o acorta solo el eje horizontal del tiempo; el eje Y mantiene siempre la escala completa.
    return ChartProjection(xs, vertices, visiblePoints, fullMinY, fullCeiling, lastPointViewX)
}

internal fun visibleChartDomain(times: List<Long>, viewport: ChartViewport): Pair<Long, Long> {
    if (times.isEmpty()) return 0L to 0L
    if (times.size == 1) return times.first() to times.first()
    val start = times.first()
    val span = times.last() - start
    if (span <= 0L) return start to start
    val visStart = start + (viewport.start * span).roundToLong()
    val visEnd = start + (viewport.end * span).roundToLong()
    return visStart to max(visStart, visEnd)
}

internal fun isSubTwoDayWindow(times: List<Long>, viewport: ChartViewport): Boolean {
    if (!viewport.isZoomed || times.size < 2) return false
    val (visStart, visEnd) = visibleChartDomain(times, viewport)
    return visEnd > visStart && visEnd - visStart < SUB_TWO_DAY_WINDOW_MS
}

internal fun formatTimestampAxisLabels(
    times: List<Long>,
    viewport: ChartViewport,
    zone: TimeZone,
    forceIncludeYear: Boolean = false,
    showMid: Boolean = true,
): ChartAxisLabels {
    if (times.isEmpty()) return ChartAxisLabels("", "", "")
    if (times.size == 1) {
        return ChartAxisLabels("", formatAxisDate(Instant.fromEpochMilliseconds(times.first()), zone, forceIncludeYear), "")
    }
    val (visStart, visEnd) = visibleChartDomain(times, viewport)
    val visSpan = visEnd - visStart
    if (visSpan <= 0L) {
        return ChartAxisLabels("", formatAxisDate(Instant.fromEpochMilliseconds(visStart), zone, forceIncludeYear), "")
    }
    val visMid = visStart + visSpan / 2L
    val startInstant = Instant.fromEpochMilliseconds(visStart)
    val midInstant = Instant.fromEpochMilliseconds(visMid)
    val endInstant = Instant.fromEpochMilliseconds(visEnd)
    val startLocal = startInstant.toLocalDateTime(zone)
    val endLocal = endInstant.toLocalDateTime(zone)
    val includeYear = forceIncludeYear || startLocal.year != endLocal.year

    if (viewport.isZoomed && visSpan < SUB_TWO_DAY_WINDOW_MS) {
        val sameDay = startLocal.date == endLocal.date
        return if (sameDay) {
            val startText = "${formatAxisDate(startInstant, zone, includeYear)} ${formatShortTime(startInstant, zone)}"
            val endText = formatShortTime(endInstant, zone)
            val midText = if (showMid) formatShortTime(midInstant, zone).takeUnless { it == endText } ?: "" else ""
            ChartAxisLabels(startText, midText, endText)
        } else {
            val startText = "${formatAxisDate(startInstant, zone, includeYear)} ${formatShortTime(startInstant, zone)}"
            val endText = "${formatAxisDate(endInstant, zone, includeYear)} ${formatShortTime(endInstant, zone)}"
            val rawMid = if (showMid) "${formatAxisDate(midInstant, zone, includeYear)} ${formatShortTime(midInstant, zone)}" else ""
            val midText = rawMid.takeUnless { it == startText || it == endText } ?: ""
            ChartAxisLabels(startText, midText, endText)
        }
    }

    val startText = formatAxisDate(startInstant, zone, includeYear)
    val endText = formatAxisDate(endInstant, zone, includeYear)
    val rawMid = if (showMid && (times.size >= 3 || viewport.isZoomed)) formatAxisDate(midInstant, zone, includeYear) else ""
    val midText = rawMid.takeUnless { it == startText || it == endText } ?: ""
    return ChartAxisLabels(startText, midText, endText)
}

internal fun formatYearMonthAxisLabels(ordinals: List<Long>, viewport: ChartViewport): ChartAxisLabels {
    if (ordinals.isEmpty()) return ChartAxisLabels("", "", "")
    if (ordinals.size == 1) return ChartAxisLabels("", formatMonthOrdinal(ordinals.first()), "")
    val (visStart, visEnd) = visibleChartDomain(ordinals, viewport)
    if (visStart == visEnd) return ChartAxisLabels("", formatMonthOrdinal(visStart), "")
    val startText = formatMonthOrdinal(visStart)
    val endText = formatMonthOrdinal(visEnd)
    val midOrd = visStart + (visEnd - visStart) / 2L
    val midText = if (viewport.isZoomed && midOrd > visStart && midOrd < visEnd) formatMonthOrdinal(midOrd) else ""
    return ChartAxisLabels(startText, midText, endText)
}

private fun formatShortTime(at: Instant, zone: TimeZone): String {
    val d = at.toLocalDateTime(zone)
    return "${d.hour.toString().padStart(2, '0')}:${d.minute.toString().padStart(2, '0')}"
}

private fun formatMonthOrdinal(ord: Long): String {
    val safeOrd = max(13L, ord)
    val year = ((safeOrd - 1L) / 12L).toInt()
    val month = ((safeOrd - 1L) % 12L + 1L).toInt()
    return formatYearMonthShort(year, month)
}

private fun interpolateValueAt(values: List<Int>, xs: List<Double>, targetX: Double): Double {
    if (targetX <= xs.first()) return values.first().toDouble()
    if (targetX >= xs.last()) return values.last().toDouble()
    for (i in 0 until xs.lastIndex) {
        if (xs[i] <= targetX && targetX <= xs[i + 1]) {
            val dx = xs[i + 1] - xs[i]
            if (dx <= 1e-12) continue
            val t = (targetX - xs[i]) / dx
            return values[i] + t * (values[i + 1] - values[i])
        }
    }
    for (i in xs.indices) {
        if (abs(xs[i] - targetX) <= 1e-12) return values[i].toDouble()
    }
    return values.last().toDouble()
}

@Composable
internal fun ChartZoomBadge(viewport: ChartViewport, modifier: Modifier = Modifier) {
    if (!viewport.isZoomed) return
    val p = Logros.palette
    Box(
        modifier
            .background(p.surface.copy(alpha = 0.88f), PillShape)
            .border(1.dp, p.border, PillShape)
            .padding(horizontal = 7.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            viewport.formatZoomLabel(),
            style = Logros.type.label.copy(fontSize = 10.sp, lineHeight = 12.sp),
            color = p.textMuted,
        )
    }
}

@Composable
internal fun ChartPanTrack(
    viewport: ChartViewport,
    color: Color,
    onViewportChange: (ChartViewport) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!viewport.isZoomedIn) return
    val p = Logros.palette
    val latestViewport by rememberUpdatedState(viewport)
    val latestOnChange by rememberUpdatedState(onViewportChange)

    Box(
        modifier
            .fillMaxWidth()
            .height(14.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val trackWidth = size.width.toFloat()
                    if (trackWidth <= 0f) return@awaitEachGesture
                    val minThumbPx = 28.dp.toPx().coerceAtMost(trackWidth)

                    fun thumbMetrics(vp: ChartViewport): Pair<Float, Float> {
                        val tw = (vp.span.toFloat() * trackWidth).coerceIn(minThumbPx, trackWidth)
                        val maxLeft = (trackWidth - tw).coerceAtLeast(0f)
                        val maxStart = 1.0 - vp.span
                        val left = if (maxStart > 1e-9) ((vp.start / maxStart) * maxLeft).toFloat() else 0f
                        return left to tw
                    }

                    var working = latestViewport

                    fun moveTo(x: Float, offset: Float) {
                        val (_, tw) = thumbMetrics(working)
                        val maxLeft = (trackWidth - tw).coerceAtLeast(0f)
                        if (maxLeft <= 0f) return
                        val newLeft = (x - offset).coerceIn(0f, maxLeft)
                        val maxStart = 1.0 - working.span
                        val next = working.panToStart((newLeft / maxLeft) * maxStart)
                        working = next
                        latestOnChange(next)
                    }

                    val (thumbLeft, thumbWidth) = thumbMetrics(working)
                    val grabOffset = if (down.position.x in thumbLeft..(thumbLeft + thumbWidth)) {
                        down.position.x - thumbLeft
                    } else {
                        moveTo(down.position.x, thumbWidth / 2f)
                        thumbWidth / 2f
                    }
                    down.consume()

                    do {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.pressed } ?: break
                        moveTo(change.position.x, grabOffset)
                        change.consume()
                    } while (event.changes.any { it.pressed })
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val trackH = 4.dp.toPx()
            val trackY = (size.height - trackH) / 2f
            drawRoundRect(
                color = p.track,
                topLeft = Offset(0f, trackY),
                size = Size(size.width, trackH),
                cornerRadius = CornerRadius(trackH / 2f, trackH / 2f),
            )
            val minThumbPx = 28.dp.toPx().coerceAtMost(size.width)
            val thumbW = (viewport.span.toFloat() * size.width).coerceIn(minThumbPx, size.width)
            val maxLeft = (size.width - thumbW).coerceAtLeast(0f)
            val maxStart = 1.0 - viewport.span
            val left = if (maxStart > 1e-9) ((viewport.start / maxStart) * maxLeft).toFloat() else 0f
            val thumbH = 6.dp.toPx()
            val thumbY = (size.height - thumbH) / 2f
            drawRoundRect(
                color = color.copy(alpha = 0.85f),
                topLeft = Offset(left, thumbY),
                size = Size(thumbW, thumbH),
                cornerRadius = CornerRadius(thumbH / 2f, thumbH / 2f),
            )
        }
    }
}

@Composable
internal fun Modifier.chartZoomAndPan(
    key: Any,
    viewport: ChartViewport,
    minZoom: Double,
    maxZoom: Double,
    plotPadding: Dp,
    onViewportChange: (ChartViewport) -> Unit,
    onTap: ((Offset, Float, Float) -> Unit)? = null,
): Modifier {
    val latestViewport by rememberUpdatedState(viewport)
    val latestMinZoom by rememberUpdatedState(minZoom)
    val latestMaxZoom by rememberUpdatedState(maxZoom)
    val latestOnChange by rememberUpdatedState(onViewportChange)
    val latestOnTap by rememberUpdatedState(onTap)

    return this.pointerInput(key) {
        var lastTapTimeMs = -1L
        var lastTapPos = Offset.Zero
        val doubleTapSlopPx = 48.dp.toPx()

        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val padPx = plotPadding.toPx()
            val plotWidthPx = (size.width - 2f * padPx).coerceAtLeast(1f)
            var panning = false
            var zoomed = false
            var pastSlop = false
            var startX = down.position.x
            var startY = down.position.y
            var startViewport = latestViewport
            var workingViewport = latestViewport
            val slop = viewConfiguration.touchSlop
            var lastPos = down.position

            do {
                val event = awaitPointerEvent()
                val pressed = event.changes.filter { it.pressed }
                val canZoom = latestMaxZoom > latestMinZoom + VIEWPORT_EPSILON
                if (pressed.size >= 2 && canZoom) {
                    if (!zoomed) {
                        workingViewport = latestViewport
                        zoomed = true
                        pastSlop = true
                        panning = false
                    }
                    val zoomChange = event.calculateZoom()
                    val prevCentroid = event.calculateCentroid(useCurrent = false)
                    val currCentroid = event.calculateCentroid(useCurrent = true)
                    if (prevCentroid != Offset.Unspecified && currCentroid != Offset.Unspecified) {
                        val prevAnchor = ((prevCentroid.x - padPx) / plotWidthPx).coerceIn(0f, 1f).toDouble()
                        val panDx = currCentroid.x - prevCentroid.x
                        var next = workingViewport
                        if (abs(zoomChange - 1f) > 0.001f) {
                            next = next.zoomByFactor(zoomChange.toDouble(), latestMaxZoom, prevAnchor, latestMinZoom)
                        }
                        if (abs(panDx) > 0.25f && next.isZoomed) {
                            next = next.panByFraction((-panDx / plotWidthPx).toDouble())
                        }
                        if (next != workingViewport) {
                            workingViewport = next
                            latestOnChange(next)
                        }
                    }
                    pressed.forEach { it.consume() }
                } else if (pressed.size == 1 && !zoomed) {
                    val change = pressed.first()
                    lastPos = change.position
                    val dx = change.position.x - startX
                    val dy = change.position.y - startY
                    if (!pastSlop && (abs(dx) > slop || abs(dy) > slop)) {
                        pastSlop = true
                        if (latestViewport.isZoomed && abs(dx) > abs(dy)) {
                            panning = true
                            startX = change.position.x
                            startViewport = latestViewport
                        }
                    }
                    if (panning) {
                        val totalDx = change.position.x - startX
                        latestOnChange(startViewport.panByFraction((-totalDx / plotWidthPx).toDouble()))
                        change.consume()
                    }
                }
            } while (event.changes.any { it.pressed })

            if (!pastSlop && !zoomed && !panning) {
                val now = down.uptimeMillis
                val isDoubleTap = lastTapTimeMs >= 0L &&
                    (now - lastTapTimeMs) <= viewConfiguration.doubleTapTimeoutMillis &&
                    (lastPos - lastTapPos).getDistance() <= doubleTapSlopPx
                if (isDoubleTap && latestMaxZoom > latestMinZoom + VIEWPORT_EPSILON) {
                    lastTapTimeMs = -1L
                    if (latestViewport.isZoomed) {
                        latestOnChange(ChartViewport.Full)
                    } else {
                        val anchor = ((lastPos.x - padPx) / plotWidthPx).coerceIn(0f, 1f).toDouble()
                        latestOnChange(latestViewport.zoomInStep(latestMaxZoom, anchor, latestMinZoom))
                    }
                } else {
                    lastTapTimeMs = now
                    lastTapPos = lastPos
                    latestOnTap?.invoke(lastPos, padPx, plotWidthPx)
                }
            }
        }
    }
}
