package dev.logros.ui.shell

import androidx.compose.material3.Text
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import dev.logros.core.model.Platform
import dev.logros.ui.input.Hint
import dev.logros.ui.input.HintAction
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class AppShellTest {
    @Test fun showsRailHintsAndStatus() = runComposeUiTest {
        var clicked: RailItem? = null
        setContent {
            AppShell(
                selected = RailItem.Games,
                items = railItems(listOf(Platform.STEAM, Platform.PSN)),
                onRail = { clicked = it },
                hints = listOf(Hint(HintAction.SYNC, "Sincronizar")),
                status = "Sincronizado hace 2 min",
            ) { Text("contenido") }
        }
        onNodeWithText("Juegos").assertExists()
        onNodeWithText("Cuentas").assertExists()
        onNodeWithText("F5").assertExists()
        onNodeWithText("Sincronizar").assertExists()
        onNodeWithText("Sincronizado hace 2 min").assertExists()
        onNodeWithText("contenido").assertExists()
        onNodeWithText("Inicio").assertExists()
        onNodeWithContentDescription("PS").assertExists()
        onNodeWithContentDescription("RA").assertDoesNotExist()
        onNodeWithText("Cuentas").performClick()
        assertEquals(RailItem.Accounts, clicked)
        onNodeWithContentDescription("Steam").performClick()
        assertEquals(RailItem.Profile(Platform.STEAM), clicked)
    }
}
