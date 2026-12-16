package dev.logros.ui.components

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import dev.logros.core.metrics.CumulativePoint
import dev.logros.core.metrics.PsnLevel
import dev.logros.core.metrics.PsnLevelMilestone
import dev.logros.core.metrics.PsnLevelTimeline
import dev.logros.core.metrics.YearMonth
import dev.logros.core.model.AchievementKey
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.ui.games.ChartPoint
import dev.logros.ui.games.ProgressChart
import dev.logros.ui.stats.parts.CUMULATIVE_CHART_TAG
import dev.logros.ui.stats.parts.CumulativeLineChartCard
import dev.logros.ui.stats.parts.PSN_CHART_TAG
import dev.logros.ui.stats.parts.PsnTimelineCard
import dev.logros.ui.theme.LogrosTheme
import kotlinx.datetime.TimeZone
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

@OptIn(ExperimentalTestApi::class)
class ChartZoomTest {
    private val utc = TimeZone.UTC

    @Test
    fun viewportStepsAnchorAndProjectionMath() {
        var vp = ChartViewport.Full
        assertFalse(vp.isZoomed)
        assertEquals("1×", vp.formatZoomLabel())

        // Pequeños incrementos continuos al abrir y al pellizcar por debajo de 1× se acumulan con fluidez.
        val gentleIn = vp.zoomByFactor(1.015, 64.0, 0.5)
        assertTrue(gentleIn.isZoomedIn)
        assertTrue(abs(gentleIn.zoom - 1.015) < 1e-6)
        assertEquals(ChartViewport.Full, gentleIn.zoomByFactor(0.99, 64.0, 0.5))

        val gentleOut = vp.zoomByFactor(0.985, 64.0, 0.5)
        assertTrue(gentleOut.isZoomedOut)
        assertTrue(abs(gentleOut.zoom - 0.985) < 1e-6)
        assertEquals(ChartViewport.Full, gentleOut.zoomByFactor(1.015, 64.0, 0.5))

        // Zoom out por pasos hasta el límite 0,2×.
        val half = vp.zoomOutStep()
        assertEquals(0.5, half.zoom, 1e-6)
        assertEquals("0,5×", half.formatZoomLabel())
        val min = half.zoomOutStep()
        assertEquals(0.2, min.zoom, 1e-6)
        assertEquals("0,2×", min.formatZoomLabel())
        assertFalse(min.canZoomOut())

        vp = vp.zoomInStep(12.0, anchorInView = 0.8)
        assertEquals(2.0, vp.zoom, 1e-6)
        assertEquals("2×", vp.formatZoomLabel())
        assertTrue(abs((0.8 - vp.start) / vp.span - 0.8) < 1e-6)

        vp = vp.zoomInStep(12.0).zoomInStep(12.0).zoomInStep(12.0)
        assertEquals(12.0, vp.zoom, 1e-6)
        assertFalse(vp.canZoomIn(12.0))

        val pannedLeft = vp.panByFraction(-100.0)
        assertEquals(0.0, pannedLeft.start, 1e-6)
        val followed = pannedLeft.ensureVisible(0.95)
        assertTrue(followed.start <= 0.95 && followed.end >= 0.95)

        val t0 = Instant.parse("2026-12-08T00:00:00Z").toEpochMilliseconds()
        val day = 86_400_000L
        val times = listOf(t0, t0 + 10 * day)
        val values = listOf(0, 100)
        val gap = projectChartSeries(times, values, 0, 100, ChartViewport(0.2, 0.4))
        assertTrue(gap.visiblePoints.isEmpty())
        assertNull(gap.lastPointViewX)
        assertEquals(2, gap.vertices.size)
        assertEquals(20.0, gap.vertices.first().value, 1e-6)
        assertEquals(40.0, gap.vertices.last().value, 1e-6)
        assertEquals(0, gap.minY)
        assertEquals(100, gap.maxY)

        // En zoom out (0,5×) la curva se encoge horizontalmente [0.25..0.75] sin puntos artificiales ni cambios en Y.
        val compressed = projectChartSeries(times, values, 0, 100, ChartViewport(-0.5, 1.5))
        assertEquals(2, compressed.vertices.size)
        assertEquals(0.25f, compressed.vertices.first().viewX, 1e-5f)
        assertEquals(0.75f, compressed.vertices.last().viewX, 1e-5f)
        assertEquals(0.75f, compressed.lastPointViewX!!, 1e-5f)
        assertEquals(0, compressed.minY)
        assertEquals(100, compressed.maxY)
    }

    @Test
    fun progressChartSupportsPinchInOutPanAndDoubleTapReset() = runComposeUiTest {
        val t0 = Instant.parse("2026-12-08T00:00:00Z")
        val dayMs = 86_400_000L
        val points = listOf(
            ChartPoint(t0, 1),
            ChartPoint(Instant.fromEpochMilliseconds(t0.toEpochMilliseconds() + 2 * dayMs), 4),
            ChartPoint(Instant.fromEpochMilliseconds(t0.toEpochMilliseconds() + 5 * dayMs), 29),
        )
        setContent {
            LogrosTheme {
                ProgressChart(
                    points = points,
                    maxY = 29,
                    startLabel = "8 dic",
                    midLabel = "10 dic",
                    endLabel = "13 dic",
                    zone = utc,
                    modifier = Modifier.width(340.dp).height(164.dp).testTag("detail-chart"),
                )
            }
        }

        onNodeWithText("2×").assertDoesNotExist()
        onNodeWithText("8 dic").assertIsDisplayed()
        onNodeWithText("13 dic").assertIsDisplayed()

        // Abrir con dos dedos (spread) amplía a 2× manteniendo el eje Y fijo (0..29).
        onNodeWithTag("detail-chart").performTouchInput {
            val cy = height * 0.45f
            pinch(
                start0 = Offset(width * 0.45f, cy),
                end0 = Offset(width * 0.35f, cy),
                start1 = Offset(width * 0.65f, cy),
                end1 = Offset(width * 0.75f, cy),
            )
        }
        onNodeWithText("2×").assertIsDisplayed()
        onNodeWithText("0").assertIsDisplayed()
        onNodeWithText("29").assertIsDisplayed()

        // Arrastrar hacia la izquierda desplaza la ventana hacia el tramo final.
        onNodeWithTag("detail-chart").performTouchInput {
            swipeLeft(startX = width * 0.9f, endX = width * 0.2f)
        }
        onNodeWithText("13 dic").assertIsDisplayed()

        // Pellizcar exactamente a la mitad vuelve de 2× a 1×.
        onNodeWithTag("detail-chart").performTouchInput {
            val cy = height * 0.45f
            pinch(
                start0 = Offset(width * 0.35f, cy),
                end0 = Offset(width * 0.45f, cy),
                start1 = Offset(width * 0.75f, cy),
                end1 = Offset(width * 0.65f, cy),
            )
        }
        onNodeWithText("2×").assertDoesNotExist()
        onNodeWithText("8 dic").assertIsDisplayed()

        // Pellizcar desde 1× hace zoom out a 0,5× ampliando el calendario visible y conservando Y fijo.
        onNodeWithTag("detail-chart").performTouchInput {
            val cy = height * 0.45f
            pinch(
                start0 = Offset(width * 0.35f, cy),
                end0 = Offset(width * 0.45f, cy),
                start1 = Offset(width * 0.75f, cy),
                end1 = Offset(width * 0.65f, cy),
            )
        }
        onNodeWithText("0,5×").assertIsDisplayed()
        onNodeWithText("0").assertIsDisplayed()
        onNodeWithText("29").assertIsDisplayed()

        // Doble toque desde 0,5× restablece a 1×; otro doble toque amplía a 2×.
        onNodeWithTag("detail-chart").performTouchInput {
            doubleClick(Offset(width * 0.6f, height * 0.45f))
        }
        onNodeWithText("0,5×").assertDoesNotExist()
        onNodeWithText("8 dic").assertIsDisplayed()

        onNodeWithTag("detail-chart").performTouchInput {
            doubleClick(Offset(width * 0.6f, height * 0.45f))
        }
        onNodeWithText("2×").assertIsDisplayed()
    }

    @Test
    fun cumulativeLineChartSupportsPinchAndKeyboardZoomInAndOut() = runComposeUiTest {
        val points = List(13) { i ->
            CumulativePoint(YearMonth(2025 + i / 12, i % 12 + 1), (i + 1) * 10)
        }
        setContent {
            LogrosTheme {
                CumulativeLineChartCard(points, modifier = Modifier.width(340.dp))
            }
        }

        val chart = onNodeWithTag(CUMULATIVE_CHART_TAG)
        onNodeWithText("ene 25").assertIsDisplayed()
        onNodeWithText("ene 26").assertIsDisplayed()

        chart.performTouchInput {
            val cy = height * 0.5f
            pinch(
                start0 = Offset(width * 0.45f, cy),
                end0 = Offset(width * 0.35f, cy),
                start1 = Offset(width * 0.65f, cy),
                end1 = Offset(width * 0.75f, cy),
            )
        }
        onNodeWithText("2×").assertIsDisplayed()
        onNodeWithText("0").assertIsDisplayed()
        onNodeWithText("130").assertIsDisplayed()

        // Teclado permite ir de 2× -> 1× -> 0,5× -> 0,2× y volver a 1× con 0.
        chart.requestFocus().performKeyInput { pressKey(Key.Minus) }
        onNodeWithText("2×").assertDoesNotExist()
        onNodeWithText("ene 25").assertIsDisplayed()

        chart.performKeyInput { pressKey(Key.Minus) }
        onNodeWithText("0,5×").assertIsDisplayed()
        onNodeWithText("0").assertIsDisplayed()
        onNodeWithText("130").assertIsDisplayed()

        chart.performKeyInput { pressKey(Key.Minus) }
        onNodeWithText("0,2×").assertIsDisplayed()

        chart.performKeyInput { pressKey(Key.Zero) }
        onNodeWithText("0,2×").assertDoesNotExist()
        onNodeWithText("ene 25").assertIsDisplayed()
    }

    @Test
    fun psnTimelineChartSupportsPinchZoomInAndOut() = runComposeUiTest {
        val game = GameKey(Platform.PSN, "astro")
        val t0 = Instant.parse("2026-01-01T00:00:00Z").toEpochMilliseconds()
        val day = 86_400_000L
        val milestones = listOf(
            PsnLevelMilestone(100, Instant.fromEpochMilliseconds(t0), AchievementKey(game, "a1"), "Trofeo 1", "Astro"),
            PsnLevelMilestone(110, Instant.fromEpochMilliseconds(t0 + 10 * day), AchievementKey(game, "a2"), "Trofeo 2", "Astro"),
            PsnLevelMilestone(125, Instant.fromEpochMilliseconds(t0 + 20 * day), AchievementKey(game, "a3"), "Trofeo 3", "Astro"),
        )
        val level = PsnLevel(125, 40.0)
        val timeline = PsnLevelTimeline(milestones, level, level, 0)

        setContent {
            LogrosTheme {
                PsnTimelineCard(timeline, utc, Modifier.width(340.dp))
            }
        }

        onNodeWithText("2×").assertDoesNotExist()
        onNodeWithTag(PSN_CHART_TAG).performTouchInput {
            val cy = height * 0.5f
            pinch(
                start0 = Offset(width * 0.45f, cy),
                end0 = Offset(width * 0.35f, cy),
                start1 = Offset(width * 0.65f, cy),
                end1 = Offset(width * 0.75f, cy),
            )
        }
        onNodeWithText("2×").assertIsDisplayed()
        onNodeWithText("100").assertIsDisplayed()
        onNodeWithText("125").assertIsDisplayed()
    }
}
