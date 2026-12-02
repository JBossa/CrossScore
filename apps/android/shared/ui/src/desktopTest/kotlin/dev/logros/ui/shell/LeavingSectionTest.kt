package dev.logros.ui.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performKeyPress
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import dev.logros.ui.input.PadAction
import dev.logros.ui.input.onPadAction
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class, InternalComposeUiApi::class)
class LeavingSectionTest {
    /** La sección que sale se traga las teclas (no actúa sobre la pila nueva) salvo las de sección, que llegan a la raíz. */
    @Test fun leavingSectionSwallowsKeysButSectionKeys() = runComposeUiTest {
        var leaving by mutableStateOf(false)
        val screen = mutableListOf<PadAction>()
        var clicks = 0
        val root = mutableListOf<Key>()
        setContent {
            Box(Modifier.onKeyEvent { if (it.type == KeyEventType.KeyDown) root += it.key; false }) {
                Box(Modifier.leavingSection(leaving)) {
                    Button(
                        onClick = { clicks++ },
                        modifier = Modifier.testTag("b").onPadAction { a ->
                            screen += a
                            a != PadAction.PREV_SECTION && a != PadAction.NEXT_SECTION
                        },
                    ) { Text("b") }
                }
            }
        }
        onNodeWithTag("b").requestFocus()
        waitUntil(timeoutMillis = 10_000) { runCatching { onNodeWithTag("b").assertIsFocused() }.isSuccess }
        // Activa: todo llega a la pantalla.
        onNodeWithTag("b").performKeyInput { pressKey(Key.PageDown) }
        waitForIdle()
        assertEquals(listOf(PadAction.NEXT_TAB), screen)

        leaving = true
        waitForIdle()
        onNodeWithTag("b").performKeyInput {
            pressKey(Key.PageDown)
            pressKey(Key.Enter)
            pressKey(Key.Escape)
        }
        waitForIdle()
        assertEquals(listOf(PadAction.NEXT_TAB), screen, "R1 o B llegaron a la pantalla que sale")
        assertEquals(0, clicks, "Enter llegó a la pantalla que sale")
        assertEquals(emptyList(), root.filter { it != Key.CtrlLeft })

        // Las de sección siguen hasta la raíz (Ctrl+AvPág y R2), también su KeyUp.
        onNodeWithTag("b").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.PageDown) } }
        onNodeWithTag("b").performKeyPress(KeyEvent(Key.ButtonR2, KeyEventType.KeyDown))
        onNodeWithTag("b").performKeyPress(KeyEvent(Key.ButtonR2, KeyEventType.KeyUp))
        waitForIdle()
        assertEquals(listOf(Key.PageDown, Key.ButtonR2), root.filter { it != Key.CtrlLeft })
    }
}
