package dev.logros.ui.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.logros.ui.input.Hint
import dev.logros.ui.input.HintAction
import dev.logros.ui.nav.Section
import dev.logros.ui.theme.LogrosTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertNull

@OptIn(ExperimentalTestApi::class)
class AppShellTest {
    private val all = Section.entries.toSet()

    @Test fun showsTitleStatusDockAndHints() = runComposeUiTest {
        var clicked: Section? = null
        setContent {
            LogrosTheme {
                AppShell(
                    section = Section.GAMES, enabled = all, onSection = { clicked = it },
                    title = "Juegos", status = "Sincronizado hace 2 min", avatarUrl = null,
                    hints = listOf(Hint(HintAction.SYNC, "Sincronizar")),
                ) { Text("contenido") }
            }
        }
        onNodeWithTag(SHELL_TITLE_TAG).assertTextEquals("Juegos")
        onNodeWithText("Sincronizado hace 2 min").assertExists()
        Section.entries.forEach { s ->
            onNodeWithTag(dockTag(s)).assertTextEquals(sectionLabel(s))
        }
        onNodeWithText("F5").assertExists()
        onNodeWithText("Sincronizar").assertExists()
        onNodeWithText("contenido").assertExists()
        onNodeWithTag(dockTag(Section.ACCOUNTS)).performClick()
        assertEquals(Section.ACCOUNTS, clicked)
    }

    @Test fun disabledDockItemIgnoresClick() = runComposeUiTest {
        var clicked: Section? = null
        setContent {
            LogrosTheme {
                AppShell(
                    section = Section.GAMES, enabled = all - Section.PROFILES, onSection = { clicked = it },
                    title = "Juegos", status = null, avatarUrl = null, hints = emptyList(),
                ) { Text("contenido") }
            }
        }
        onNodeWithTag(dockTag(Section.PROFILES))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Disabled))
            .performClick()
        waitForIdle()
        assertNull(clicked)
    }

    @Test fun shellTitleOverridesTitle() = runComposeUiTest {
        var showDetail by mutableStateOf(true)
        setContent {
            LogrosTheme {
                AppShell(
                    section = Section.GAMES, enabled = all, onSection = {},
                    title = "Juegos", status = null, avatarUrl = null, hints = emptyList(),
                ) {
                    if (showDetail) {
                        ShellTitle("Hollow Knight")
                        Text("detalle")
                    } else {
                        Text("lista")
                    }
                }
            }
        }
        onNodeWithTag(SHELL_TITLE_TAG).assertTextEquals("Hollow Knight")
        showDetail = false
        waitForIdle()
        onNodeWithTag(SHELL_TITLE_TAG).assertTextEquals("Juegos")
    }

    @Test fun longTitleKeepsStatusVisible() = runComposeUiTest {
        setContent {
            LogrosTheme {
                Box(Modifier.size(800.dp, 480.dp).clipToBounds()) {
                    AppShell(
                        section = Section.GAMES, enabled = all, onSection = {},
                        title = "Título larguísimo ".repeat(12).take(200), status = "Sincronizado hace 5 min",
                        avatarUrl = null, hints = emptyList(),
                    ) { Text("contenido") }
                }
            }
        }
        onNodeWithText("Sincronizado hace 5 min").assertIsDisplayed()
    }

    /** Un estado largo se corta con «…» y no aprieta el título ni el avatar (640×360 dp). */
    @Test fun longStatusIsEllipsizedAndKeepsTitleAndAvatar() = runComposeUiTest {
        val status = "No se pudo sincronizar PSN: la sesión caducó, vuelve a vincular la cuenta desde Cuentas."
        setContent {
            LogrosTheme {
                Box(Modifier.size(640.dp, 360.dp).clipToBounds()) {
                    AppShell(
                        section = Section.HOME, enabled = all, onSection = {},
                        title = "Inicio", status = status, avatarUrl = null, hints = emptyList(),
                    ) { Text("contenido") }
                }
            }
        }
        onNodeWithTag(SHELL_TITLE_TAG).assertIsDisplayed()
        assertShownWhole(SHELL_TITLE_TAG, "Inicio")
        onNodeWithTag(SHELL_STATUS_TAG).assertIsDisplayed()
        // Cortado dentro de su caja (con «…»): se ve solo el principio y no se sale.
        textLayout(SHELL_STATUS_TAG).let {
            assertTrue(it.getLineEnd(0, visibleEnd = true) < status.length, "estado sin cortar")
            assertFalse(it.didOverflowWidth, "estado fuera de su caja")
        }
        onNodeWithTag(SHELL_AVATAR_TAG).assertIsDisplayed().assertWidthIsEqualTo(36.dp).assertHeightIsEqualTo(36.dp)
    }

    /** El texto de [tag] es [expected] y se ve entero (en Skia `isLineEllipsized` no informa del «…»). */
    private fun ComposeUiTest.assertShownWhole(tag: String, expected: String) {
        onNodeWithTag(tag).assertTextEquals(expected).assertIsDisplayed()
        assertEquals(expected.length, textLayout(tag).getLineEnd(0, visibleEnd = true), "«$expected» cortado")
    }

    private fun ComposeUiTest.textLayout(tag: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!.invoke(results)
        return results.single()
    }

    @Test fun shortWindowKeepsBarsAndContent() = runComposeUiTest {
        setContent {
            LogrosTheme {
                Box(Modifier.size(800.dp, 480.dp).clipToBounds()) {
                    AppShell(
                        section = Section.HOME, enabled = all, onSection = {},
                        title = "Inicio", status = "Sincronizado hace 5 min", avatarUrl = null,
                        hints = listOf(
                            Hint(HintAction.CONFIRM, "Abrir"), Hint(HintAction.BACK, "Atrás"),
                            Hint(HintAction.TABS, "Pestañas"), Hint(HintAction.SYNC, "Sincronizar"),
                        ),
                    ) { Text("contenido") }
                }
            }
        }
        Section.entries.forEach { onNodeWithTag(dockTag(it)).assertIsDisplayed() }
        onNodeWithText("contenido").assertIsDisplayed()
    }
}
