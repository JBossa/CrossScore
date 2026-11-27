package dev.logros.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.logros.ui.theme.LogrosTheme
import dev.logros.ui.theme.PillShape
import kotlin.test.Test
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class GlassTest {
    @Test
    fun pillShowsText() = runComposeUiTest {
        setContent { LogrosTheme(dark = false) { Pill("Jugado") } }
        onNodeWithText("Jugado").assertExists()
    }

    @Test
    fun dataChipShowsLabelAndValue() = runComposeUiTest {
        setContent { LogrosTheme(dark = false) { DataChip("Jugado", "52 h") } }
        onNodeWithText("Jugado").assertExists()
        onNodeWithText("52 h").assertExists()
    }

    @Test
    fun focusGlowKeepsElementFocusable() = runComposeUiTest {
        val requester = FocusRequester()
        setContent {
            LogrosTheme(dark = false) {
                Box(Modifier.testTag("t").focusRequester(requester).focusGlow(PillShape).focusable())
            }
        }
        runOnIdle { requester.requestFocus() }
        onNodeWithTag("t").assertIsFocused()
    }

    /** En claro (con sombra) el vidrio no recorta lo que asoma de él: el halo de foco de un elemento junto al borde. */
    @Test
    fun lightGlassDoesNotClipItsContent() {
        for (dark in listOf(false, true)) {
            runComposeUiTest {
                setContent {
                    LogrosTheme(dark = dark) {
                        Box(Modifier.padding(40.dp)) {
                            Box(Modifier.size(100.dp).glass()) {
                                Box(Modifier.offset(x = (-30).dp, y = 40.dp).size(20.dp).background(Color.Red))
                            }
                        }
                    }
                }
                waitForIdle()
                val img = onRoot().captureToImage().toPixelMap()
                // Centro del cuadro rojo, que queda entero fuera del vidrio (a su izquierda).
                val c = with(density) { img[(40.dp - 20.dp).roundToPx(), (40.dp + 50.dp).roundToPx()] }
                assertTrue(c.red > 0.9f && c.green < 0.1f && c.blue < 0.1f, "recortado dark=$dark: $c")
            }
        }
    }
}
