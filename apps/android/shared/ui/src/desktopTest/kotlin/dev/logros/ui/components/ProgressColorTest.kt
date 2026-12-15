package dev.logros.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.logros.ui.games.ChartPoint
import dev.logros.ui.games.ProgressChart
import dev.logros.core.metrics.StatsHighlights
import dev.logros.ui.stats.parts.StatsHighlightsCard
import dev.logros.ui.theme.AccentColor
import dev.logros.ui.theme.LogrosTheme
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant

@OptIn(ExperimentalTestApi::class)
class ProgressColorTest {
    private fun ComposeUiTest.shows(tag: String, color: Color): Boolean {
        val img = onNodeWithTag(tag).captureToImage().toPixelMap()
        for (x in 0 until img.width) for (y in 0 until img.height) {
            val c = img[x, y]
            if (abs(c.red - color.red) < 0.02f && abs(c.green - color.green) < 0.02f && abs(c.blue - color.blue) < 0.02f) {
                return true
            }
        }
        return false
    }

    /** La barra, el anillo y la gráfica de progreso de las pantallas heredadas van en el acento elegido, no en el azul fijo. */
    @Test fun progressFollowsTheAccent() = runComposeUiTest {
        val points = listOf(
            ChartPoint(Instant.fromEpochMilliseconds(0), 1),
            ChartPoint(Instant.fromEpochMilliseconds(1_000), 5),
        )
        setContent {
            LogrosTheme(dark = true, accent = AccentColor.VERDE) {
                Column {
                    ProgressBar(1f, Modifier.width(100.dp).testTag("bar"))
                    ProgressRing(100.0, Modifier.testTag("ring"), label = null)
                    ProgressChart(points, Modifier.width(100.dp).height(60.dp).testTag("chart"))
                }
            }
        }
        waitForIdle()
        listOf("bar", "ring", "chart").forEach { assertTrue(shows(it, AccentColor.VERDE.bright), "$it sin el acento") }
    }

    /** El completado medio de todas las plataformas va de foil; filtrado por una, no. */
    @Test fun onlyTheGlobalAverageIsChrome() = runComposeUiTest {
        val highlights = StatsHighlights(289, 252, 104, 118, 0, 6306, 6306, 0, 59.0, null, 41, null, null, emptyList())
        setContent {
            LogrosTheme(dark = true, accent = AccentColor.VERDE) {
                Column(Modifier.width(400.dp)) {
                    StatsHighlightsCard(highlights, Modifier.testTag("global"))
                    StatsHighlightsCard(highlights, Modifier.testTag("platform"), global = false)
                }
            }
        }
        waitForIdle()
        assertFalse(shows("global", AccentColor.VERDE.bright), "el global sigue en el acento")
        assertTrue(shows("platform", AccentColor.VERDE.bright), "el filtrado perdió su color")
    }
}
