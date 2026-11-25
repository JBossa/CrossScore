package dev.logros.ui.design

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import dev.logros.ui.theme.LogrosTheme
import dev.logros.ui.theme.PillShape
import kotlin.test.Test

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
}
