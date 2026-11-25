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
import androidx.compose.material3.Button
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.platform.testTag
import dev.logros.ui.games.GAME_DETAIL_HINTS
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
    private fun ComposeUiTest.assertShownWhole(tag: String, expected: String) =
        assertShownWhole(onNodeWithTag(tag), expected)

    private fun assertShownWhole(node: SemanticsNodeInteraction, expected: String) {
        node.assertTextEquals(expected).assertIsDisplayed()
        assertEquals(expected.length, textLayout(node).getLineEnd(0, visibleEnd = true), "«$expected» cortado")
    }

    private fun ComposeUiTest.textLayout(tag: String): TextLayoutResult = textLayout(onNodeWithTag(tag))

    private fun textLayout(node: SemanticsNodeInteraction): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        node.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!.invoke(results)
        return results.single()
    }

    /** Las pistas del detalle de un juego se leen enteras al tamaño del Thor (960×540 dp). */
    @Test fun gameDetailHintsAreWholeAtThorSize() = runComposeUiTest {
        setContent {
            LogrosTheme {
                Box(Modifier.size(960.dp, 540.dp).clipToBounds()) {
                    AppShell(
                        section = Section.GAMES, enabled = all, onSection = {},
                        title = "Hollow Knight", status = "Sincronizado hace 5 min", avatarUrl = null,
                        hints = GAME_DETAIL_HINTS,
                    ) { Text("contenido") }
                }
            }
        }
        GAME_DETAIL_HINTS.forEach { assertShownWhole(onNodeWithText(it.text), it.text) }
        Section.entries.forEach { onNodeWithTag(dockTag(it)).assertIsDisplayed() }
    }

    /**
     * Si el Thor se queda L2/R2, al dock se llega con el D-pad: abajo desde el contenido, a los lados por el dock. En
     * escritorio las flechas no mueven el foco: se mueve como lo hace el D-pad en Android, con `moveFocus`.
     */
    @Test fun dpadReachesDockAndMovesAlongIt() = runComposeUiTest {
        var clicked: Section? = null
        lateinit var focus: FocusManager
        setContent {
            focus = LocalFocusManager.current
            LogrosTheme {
                AppShell(
                    section = Section.ACCOUNTS, enabled = all, onSection = { clicked = it },
                    title = "Cuentas", status = null, avatarUrl = null, hints = emptyList(),
                ) {
                    Button(onClick = {}, modifier = Modifier.testTag("contenido")) { Text("Vincular") }
                }
            }
        }
        onNodeWithTag("contenido").requestFocus()
        waitFocused("contenido")
        runOnIdle { focus.moveFocus(FocusDirection.Down) }
        // Entra por el botón de la sección actual, no por el primero ni por el más cercano.
        waitFocused(dockTag(Section.ACCOUNTS))
        runOnIdle { focus.moveFocus(FocusDirection.Left) }
        waitFocused(dockTag(Section.PROFILES))
        runOnIdle { focus.moveFocus(FocusDirection.Left) }
        waitFocused(dockTag(Section.GAMES))
        runOnIdle { focus.moveFocus(FocusDirection.Right) }
        waitFocused(dockTag(Section.PROFILES))
        assertNull(clicked)
        onNode(isFocused()).performKeyInput { pressKey(Key.Enter) }
        waitUntil(timeoutMillis = 10_000) { clicked == Section.PROFILES }
    }

    private fun ComposeUiTest.waitFocused(tag: String) =
        waitUntil(timeoutMillis = 10_000) { runCatching { onNodeWithTag(tag).assertIsFocused() }.isSuccess }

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
