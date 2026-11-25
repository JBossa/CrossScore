package dev.logros.ui.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runComposeUiTest
import dev.logros.ui.input.onRootPadAction
import dev.logros.ui.theme.LogrosTheme
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class ShellFocusTest {
    private class Counts {
        var syncs = 0
        var backs = 0
        var leaked = 0
    }

    /** Raíz como la de AppRoot (en la raíz de la navegación: back() devuelve false) y una pantalla tipo Cuentas sin foco inicial. */
    private fun ComposeUiTest.rootWithAccountsLikeScreen(c: Counts) = setContent {
        LogrosTheme {
            // Lo que la raíz no consuma llega aquí: en Android iría a la traducción de teclas del sistema (B → atrás).
            Box(Modifier.fillMaxSize().onKeyEvent { if (it.type == KeyEventType.KeyDown) c.leaked++; false }) {
                Box(Modifier.fillMaxSize().onRootPadAction(onSync = { c.syncs++ }, onBack = { c.backs++; false }, onSection = {})) {
                    AppShell(selected = RailItem.Accounts, items = railItems(emptyList()), onRail = {}, hints = emptyList(), status = null) {
                        Column {
                            Text("Pantalla sin foco inicial")
                            Button(onClick = {}) { Text("Vincular") }
                        }
                    }
                }
            }
        }
    }

    /** Sin foco Compose no entrega teclas: el armazón lo pone en el botón del riel y F5/Esc llegan a la raíz. */
    @Test fun nothingFocusedFallsBackToSelectedRailButton() = runComposeUiTest {
        val c = Counts()
        rootWithAccountsLikeScreen(c)
        waitUntil(timeoutMillis = 10_000) { runCatching { onNodeWithText("Cuentas").assertIsFocused() }.isSuccess }
        onNodeWithText("Cuentas").performKeyInput {
            pressKey(Key.F5)
            pressKey(Key.Escape)
        }
        waitUntil(timeoutMillis = 10_000) { c.syncs == 1 && c.backs == 1 }
    }

    /** La raíz consume toda acción del mando, también BACK en la raíz (si no, B sería el atrás de Android y cerraría la app). */
    @Test fun rootHandlesAndConsumesEveryPadAction() = runComposeUiTest {
        val c = Counts()
        rootWithAccountsLikeScreen(c)
        onNodeWithText("Vincular").requestFocus()
        waitUntil(timeoutMillis = 10_000) { runCatching { onNodeWithText("Vincular").assertIsFocused() }.isSuccess }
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
        }
        waitForIdle()
        assertEquals(2, c.syncs)
        assertEquals(2, c.backs)
        assertEquals(0, c.leaked)
    }

    /** Perfil seleccionado cuyo botón ya no está en el riel (plataforma desvinculada): el respaldo va al primer elemento. */
    @Test fun selectedItemMissingFromRailFallsBackToFirstItem() = runComposeUiTest {
        setContent {
            LogrosTheme {
                AppShell(
                    selected = RailItem.Profile(dev.logros.core.model.Platform.PSN), items = railItems(emptyList()),
                    onRail = {}, hints = emptyList(), status = null,
                ) { Text("Sin foco") }
            }
        }
        waitUntil(timeoutMillis = 10_000) { runCatching { onNodeWithText("Inicio").assertIsFocused() }.isSuccess }
    }
}
