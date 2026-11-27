package dev.logros.ui.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performKeyPress
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.dp
import dev.logros.core.model.Platform
import dev.logros.ui.input.onRootPadAction
import dev.logros.ui.nav.Section
import dev.logros.ui.theme.LogrosTheme
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class, InternalComposeUiApi::class)
class ShellFocusTest {
    private class Counts {
        var syncs = 0
        var backs = 0
        var leaked = 0
        val sections = mutableListOf<Int>()
    }

    /** Ctrl no es una acción del mando: llega a la raíz sin consumir y no cuenta como fuga. */
    private val modifierKeys = setOf(Key.CtrlLeft, Key.CtrlRight)

    private lateinit var focus: FocusManager

    /**
     * Raíz como la de AppRoot (en la raíz de la navegación: back() devuelve false) y una pantalla tipo Ajustes sin foco
     * inicial; con [showButton] en false, la pantalla no tiene nada enfocable.
     */
    private fun ComposeUiTest.rootWithSettingsLikeScreen(
        c: Counts,
        section: Section = Section.SETTINGS,
        showButton: () -> Boolean = { true },
    ) = setContent {
        focus = LocalFocusManager.current
        LogrosTheme {
            // Lo que la raíz no consuma llega aquí: en Android iría a la traducción de teclas del sistema (B → atrás).
            Box(
                Modifier.fillMaxSize().onKeyEvent {
                    if (it.type == KeyEventType.KeyDown && it.key !in modifierKeys) c.leaked++
                    false
                },
            ) {
                Box(
                    Modifier.fillMaxSize().onRootPadAction(
                        onSync = { c.syncs++ }, onBack = { c.backs++; false }, onSection = { c.sections += it },
                    ),
                ) {
                    AppShell(
                        section = section, enabled = Section.entries.toSet(), onSection = {},
                        profiles = listOf(SidebarProfile(Platform.PSN, "user-psn", null)), currentProfile = null,
                        onProfile = {}, onAddProfile = {}, sync = SidebarSync("Sin sincronizar", SyncDot.NEVER),
                        onSync = {}, hints = emptyList(),
                    ) {
                        Column {
                            Text("Pantalla sin foco inicial")
                            if (showButton()) Button(onClick = {}) { Text("Vincular") }
                        }
                    }
                }
            }
        }
    }

    private fun ComposeUiTest.waitFocusedText(text: String) =
        waitUntil(timeoutMillis = 10_000) { runCatching { onNodeWithText(text).assertIsFocused() }.isSuccess }

    private fun ComposeUiTest.waitFocusedTag(tag: String) =
        waitUntil(timeoutMillis = 10_000) { runCatching { onNodeWithTag(tag).assertIsFocused() }.isSuccess }

    /** Sin foco Compose no entrega teclas: el armazón lo pone en el primer elemento del contenido y F5/Esc llegan a la raíz. */
    @Test fun nothingFocusedFallsBackToFirstContentElement() = runComposeUiTest {
        val c = Counts()
        rootWithSettingsLikeScreen(c)
        waitFocusedText("Vincular")
        onNodeWithText("Vincular").performKeyInput {
            pressKey(Key.F5)
            pressKey(Key.Escape)
        }
        waitUntil(timeoutMillis = 10_000) { c.syncs == 1 && c.backs == 1 }
    }

    /** Sin nada enfocable en el contenido, el respaldo va al elemento de la barra de la sección actual (no al primero). */
    @Test fun noFocusableContentFallsBackToSidebar() = runComposeUiTest {
        val c = Counts()
        rootWithSettingsLikeScreen(c, section = Section.SETTINGS, showButton = { false })
        waitFocusedTag(sidebarTag(Section.SETTINGS))
    }

    /** La raíz consume toda acción del mando, también BACK en la raíz (si no, B sería el atrás de Android y cerraría la app). */
    @Test fun rootHandlesAndConsumesEveryPadAction() = runComposeUiTest {
        val c = Counts()
        rootWithSettingsLikeScreen(c)
        onNodeWithText("Vincular").requestFocus()
        waitFocusedText("Vincular")
        onNode(isFocused()).performKeyInput { pressKey(Key.F5) }
        waitUntil(timeoutMillis = 10_000) { c.syncs == 1 }
        onNode(isFocused()).performKeyInput {
            pressKey(Key.Escape)
            pressKey(Key.PageUp)
            pressKey(Key.PageDown)
            pressKey(Key.F2)
            pressKey(Key.ButtonB)
            pressKey(Key.ButtonX)
            pressKey(Key.ButtonY)
            pressKey(Key.ButtonL1)
            pressKey(Key.ButtonR1)
            pressKey(Key.ButtonL2)
            pressKey(Key.ButtonR2)
            withKeyDown(Key.CtrlLeft) { pressKey(Key.PageUp) }
            withKeyDown(Key.CtrlLeft) { pressKey(Key.PageDown) }
            pressKey(Key.ButtonSelect)
            pressKey(Key.ButtonStart)
            pressKey(Key.F3)
        }
        waitForIdle()
        assertEquals(2, c.syncs)
        assertEquals(2, c.backs)
        assertEquals(listOf(-1, 1, -1, 1), c.sections)
        assertEquals(0, c.leaked)
    }

    /** Un gatillo o Ctrl+AvPág mantenido repite KeyDown sin KeyUp: un solo cambio de sección por pulsación. */
    @Test fun heldSectionKeyFiresOncePerPress() = runComposeUiTest {
        val c = Counts()
        rootWithSettingsLikeScreen(c)
        onNodeWithText("Vincular").requestFocus()
        waitFocusedText("Vincular")
        val down = KeyEvent(Key.ButtonR2, KeyEventType.KeyDown)
        onNode(isFocused()).performKeyPress(down)
        onNode(isFocused()).performKeyPress(down)
        waitForIdle()
        assertEquals(listOf(1), c.sections)
        onNode(isFocused()).performKeyPress(KeyEvent(Key.ButtonR2, KeyEventType.KeyUp))
        onNode(isFocused()).performKeyPress(down)
        waitForIdle()
        assertEquals(listOf(1, 1), c.sections)
        assertEquals(0, c.leaked)
    }

    /**
     * Sin foco no llegan teclas: el KeyUp de una pulsación que cambió de pantalla se pierde. Al perder el foco se
     * olvidan las teclas pulsadas, para que la pulsación siguiente no se tome por una repetición.
     */
    @Test fun sectionKeyAfterFocusLossFiresAgain() = runComposeUiTest {
        val c = Counts()
        var showButton by mutableStateOf(true)
        rootWithSettingsLikeScreen(c, showButton = { showButton })
        onNodeWithText("Vincular").requestFocus()
        waitFocusedText("Vincular")
        onNode(isFocused()).performKeyPress(KeyEvent(Key.ButtonR2, KeyEventType.KeyDown))
        showButton = false
        waitForIdle()
        showButton = true
        waitForIdle()
        onNodeWithText("Vincular").requestFocus()
        waitFocusedText("Vincular")
        onNode(isFocused()).performKeyPress(KeyEvent(Key.ButtonR2, KeyEventType.KeyDown))
        waitForIdle()
        assertEquals(listOf(1, 1), c.sections)
    }

    /**
     * A la izquierda del contenido el D-pad entra en la barra por el elemento de la sección actual, no por el más
     * cercano. En escritorio las flechas no mueven el foco: se mueve como lo hace el D-pad en Android, con `moveFocus`.
     */
    /** Contenido con dos botones: «Primero» arriba (a la altura de Inicio) y «Segundo» más abajo. */
    private fun ComposeUiTest.shellWithTwoButtons() = setContent {
        focus = LocalFocusManager.current
        LogrosTheme {
            AppShell(
                section = Section.HOME, enabled = Section.entries.toSet(), onSection = {},
                profiles = listOf(SidebarProfile(Platform.PSN, "user-psn", null)), currentProfile = null,
                onProfile = {}, onAddProfile = {}, sync = SidebarSync("Sin sincronizar", SyncDot.NEVER),
                onSync = {}, hints = emptyList(),
            ) {
                Column {
                    Button(onClick = {}) { Text("Primero") }
                    Spacer(Modifier.height(200.dp))
                    Button(onClick = {}) { Text("Segundo") }
                }
            }
        }
    }

    /** Izquierda a la barra y derecha de vuelta: el foco vuelve al elemento del contenido que lo tenía, no al más cercano. */
    @Test fun dpadRightFromSidebarReturnsToLastContentElement() = runComposeUiTest {
        shellWithTwoButtons()
        onNodeWithText("Segundo").requestFocus()
        waitFocusedText("Segundo")
        runOnIdle { focus.moveFocus(FocusDirection.Left) }
        waitFocusedTag(sidebarTag(Section.HOME))
        runOnIdle { focus.moveFocus(FocusDirection.Right) }
        waitFocusedText("Segundo")
    }

    /** Volver al contenido pidiendo el foco de un elemento concreto (el foco inicial de otra pantalla) no se desvía. */
    @Test fun focusRequestIntoContentIsNotRedirected() = runComposeUiTest {
        shellWithTwoButtons()
        onNodeWithText("Segundo").requestFocus()
        waitFocusedText("Segundo")
        runOnIdle { focus.moveFocus(FocusDirection.Left) }
        waitFocusedTag(sidebarTag(Section.HOME))
        onNodeWithText("Primero").requestFocus()
        waitFocusedText("Primero")
        waitForIdle()
        onNodeWithText("Primero").assertIsFocused()
    }

    @Test fun dpadLeftFromContentLandsOnSelectedItem() = runComposeUiTest {
        val c = Counts()
        rootWithSettingsLikeScreen(c, section = Section.GAMES)
        onNodeWithText("Vincular").requestFocus()
        waitFocusedText("Vincular")
        runOnIdle { focus.moveFocus(FocusDirection.Left) }
        waitFocusedTag(sidebarTag(Section.GAMES))
    }
}
