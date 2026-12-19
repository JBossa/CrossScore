package dev.logros.ui.shell

import dev.logros.ui.design.GlowHaloWidth

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import dev.logros.core.model.Platform
import dev.logros.ui.games.GAME_DETAIL_HINTS
import dev.logros.ui.input.Hint
import dev.logros.ui.input.HintAction
import dev.logros.ui.nav.Section
import dev.logros.ui.theme.LogrosTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class AppShellTest {
    private val all = Section.entries.toSet()
    private val profiles = listOf(
        SidebarProfile(Platform.PSN, "user-psn", null),
        SidebarProfile(Platform.STEAM, "user-steam", null),
    )
    private val synced = SidebarSync("Sincronizado hace 2 min", SyncDot.OK)

    @Test fun showsSidebarContentAndHints() = runDesktopComposeUiTest(1280, 720) {
        var clicked: Section? = null
        setContent {
            LogrosTheme {
                AppShell(
                    section = Section.GAMES, enabled = all, onSection = { clicked = it },
                    profiles = profiles, currentProfile = null, onProfile = {}, onAddProfile = {},
                    sync = synced, onSync = {}, hints = listOf(Hint(HintAction.SYNC, "Sincronizar")),
                ) { Text("contenido") }
            }
        }
        listOf(Section.HOME, Section.GAMES, Section.STATS, Section.SETTINGS).forEach { s ->
            onNodeWithTag(sidebarTag(s)).assertTextEquals(sectionLabel(s))
        }
        onNodeWithText("Sincronizado hace 2 min").assertIsDisplayed()
        onNodeWithText("F5").assertIsDisplayed()
        onNodeWithText("Sincronizar").assertIsDisplayed()
        onNodeWithText("contenido").assertIsDisplayed()
        onNodeWithTag(sidebarTag(Section.HOME)).performClick()
        assertEquals(Section.HOME, clicked)
    }

    @Test fun disabledSidebarItemIgnoresClick() = runComposeUiTest {
        var clicked: Section? = null
        setContent {
            LogrosTheme {
                AppShell(
                    section = Section.HOME, enabled = all - Section.GAMES, onSection = { clicked = it },
                    profiles = profiles, currentProfile = null, onProfile = {}, onAddProfile = {},
                    sync = synced, onSync = {}, hints = emptyList(),
                ) { Text("contenido") }
            }
        }
        onNodeWithTag(sidebarTag(Section.GAMES))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Disabled))
            .performClick()
        waitForIdle()
        assertNull(clicked)
    }

    /** Un estado de sincronización largo se corta con «…» dentro de la barra y no aparta Ajustes. */
    @Test fun longSyncTextIsCutAndKeepsSettings() = runDesktopComposeUiTest(1280, 720) {
        val status = "No se pudo sincronizar PSN: la sesión caducó, vuelve a vincular la cuenta desde Ajustes."
        setContent {
            LogrosTheme {
                AppShell(
                    section = Section.HOME, enabled = all, onSection = {}, profiles = profiles,
                    currentProfile = null, onProfile = {}, onAddProfile = {},
                    sync = SidebarSync(status, SyncDot.ERROR), onSync = {}, hints = emptyList(),
                ) { Text("contenido") }
            }
        }
        val node = onNodeWithText(status, useUnmergedTree = true).assertIsDisplayed()
        textLayout(node).let {
            assertTrue(it.getLineEnd(it.lineCount - 1, visibleEnd = true) < status.length, "estado sin cortar")
            assertFalse(it.didOverflowWidth, "estado fuera de su caja")
        }
        onNodeWithTag(sidebarTag(Section.SETTINGS)).assertIsDisplayed()
        onNodeWithTag(SIDEBAR_SYNC_TAG).assertIsDisplayed()
    }

    /** Las pistas del detalle de un juego se leen enteras al tamaño del Thor (960×540 dp), con el riel. */
    @Test fun gameDetailHintsAreWholeAtThorSize() = runComposeUiTest {
        setContent {
            LogrosTheme {
                Box(Modifier.size(960.dp, 540.dp).clipToBounds()) {
                    AppShell(
                        section = Section.GAMES, enabled = all, onSection = {}, profiles = profiles,
                        currentProfile = null, onProfile = {}, onAddProfile = {}, sync = synced, onSync = {},
                        hints = GAME_DETAIL_HINTS,
                    ) { Text("contenido") }
                }
            }
        }
        GAME_DETAIL_HINTS.forEach { assertShownWhole(onNodeWithText(it.text), it.text) }
        listOf("Inicio", "Juegos", "Ajustes").forEach { onNodeWithContentDescription(it).assertIsDisplayed() }
    }

    /**
     * Con el D-pad: a la izquierda del contenido se entra por el elemento seleccionado, arriba y abajo se recorre la
     * barra (sin salirse de ella por arriba ni entrar desde el contenido por abajo) y a la derecha se vuelve al
     * contenido. En escritorio las flechas no mueven el foco: se mueve como lo hace el D-pad en Android, con `moveFocus`.
     */
    @Test fun dpadWalksTheSidebar() = runDesktopComposeUiTest(1280, 720) {
        var clicked: Section? = null
        lateinit var focus: FocusManager
        setContent {
            focus = LocalFocusManager.current
            LogrosTheme {
                AppShell(
                    section = Section.SETTINGS, enabled = all, onSection = { clicked = it },
                    profiles = profiles, currentProfile = null, onProfile = {}, onAddProfile = {},
                    sync = synced, onSync = {}, hints = emptyList(),
                ) {
                    Button(onClick = {}, modifier = Modifier.testTag("contenido")) { Text("Vincular") }
                }
            }
        }
        onNodeWithTag("contenido").requestFocus()
        waitFocused("contenido")
        // Abajo desde el contenido no se entra en la barra.
        runOnIdle { focus.moveFocus(FocusDirection.Down) }
        waitForIdle()
        onNodeWithTag("contenido").assertIsFocused()
        runOnIdle { focus.moveFocus(FocusDirection.Left) }
        waitFocused(sidebarTag(Section.SETTINGS))
        val upwards = listOf(
            SIDEBAR_SYNC_TAG, SIDEBAR_ADD_PROFILE_TAG, sidebarProfileTag(Platform.STEAM),
            sidebarProfileTag(Platform.PSN), sidebarTag(Section.STATS), sidebarTag(Section.TIER_LISTS), sidebarTag(Section.BACKLOG),
            sidebarTag(Section.HALL_OF_FAME), sidebarTag(Section.GAMES), sidebarTag(Section.HOME),
        )
        upwards.forEach { tag ->
            runOnIdle { focus.moveFocus(FocusDirection.Up) }
            waitFocused(tag)
        }
        // Arriba del todo no se sale de la barra (el botón del contenido queda más arriba).
        runOnIdle { focus.moveFocus(FocusDirection.Up) }
        waitForIdle()
        onNodeWithTag(sidebarTag(Section.HOME)).assertIsFocused()
        runOnIdle { focus.moveFocus(FocusDirection.Down) }
        waitFocused(sidebarTag(Section.GAMES))
        assertNull(clicked)
        onNode(isFocused()).performKeyInput { pressKey(Key.Enter) }
        waitUntil(timeoutMillis = 10_000) { clicked == Section.GAMES }
        runOnIdle { focus.moveFocus(FocusDirection.Right) }
        waitFocused("contenido")
    }

    /**
     * Riel en una pantalla baja (640×360 dp) con las cuatro cuentas: no cabe entero y lo de arriba se desplaza. Cada
     * elemento se ve o se alcanza desplazando, y con el D-pad se baja de Inicio a Ajustes por todos ellos, viendo cada
     * uno al enfocarlo (con su halo entero: el desplazamiento no lo recorta) y sin salir del riel (abajo del todo, el
     * foco se queda en Ajustes); y se vuelve a subir igual.
     */
    @Test fun railAt640x360WithFourProfilesIsReachableAndWalkable() = runDesktopComposeUiTest(640, 360) {
        lateinit var focus: FocusManager
        val four = listOf(
            SidebarProfile(Platform.PSN, "user-psn", null),
            SidebarProfile(Platform.STEAM, "user-steam", null),
            SidebarProfile(Platform.RETROACHIEVEMENTS, "user-ra", null),
            SidebarProfile(Platform.XBOX, "user-xbox", null),
        )
        setContent {
            focus = LocalFocusManager.current
            LogrosTheme {
                AppShell(
                    section = Section.HOME, enabled = all, onSection = {}, profiles = four, currentProfile = null,
                    onProfile = {}, onAddProfile = {}, sync = synced, onSync = {}, hints = emptyList(),
                ) {
                    Button(onClick = {}, modifier = Modifier.testTag("contenido")) { Text("Vincular") }
                }
            }
        }
        val scrolled = listOf(Section.HOME, Section.GAMES, Section.HALL_OF_FAME, Section.BACKLOG, Section.TIER_LISTS, Section.STATS).map(::sidebarTag) +
            four.map { sidebarProfileTag(it.platform) }
        val fixed = listOf(SIDEBAR_SYNC_TAG, sidebarTag(Section.SETTINGS))
        onNodeWithTag(SIDEBAR_ADD_PROFILE_TAG).assertDoesNotExist()
        // No cabe: algo de lo desplazable empieza fuera de la vista.
        assertTrue(scrolled.any { runCatching { onNodeWithTag(it).assertIsDisplayed() }.isFailure }, "el riel cabe entero")
        scrolled.forEach { onNodeWithTag(it).performScrollTo().assertIsDisplayed() }
        fixed.forEach { onNodeWithTag(it).assertIsDisplayed() }

        val viewport = onNode(hasScrollAction()).fetchSemanticsNode().boundsInRoot
        val halo = with(density) { GlowHaloWidth.toPx() }
        fun assertWholeHalo(tag: String) {
            if (tag !in scrolled) return
            val b = onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
            assertTrue(b.top - halo >= viewport.top - 1f && b.bottom + halo <= viewport.bottom + 1f, "halo de $tag recortado")
        }

        onNodeWithTag(sidebarTag(Section.HOME)).performScrollTo().requestFocus()
        waitFocused(sidebarTag(Section.HOME))
        val order = scrolled + fixed
        order.drop(1).forEach { tag ->
            runOnIdle { focus.moveFocus(FocusDirection.Down) }
            waitFocused(tag)
            waitForIdle()
            onNodeWithTag(tag).assertIsDisplayed()
            assertWholeHalo(tag)
        }
        runOnIdle { focus.moveFocus(FocusDirection.Down) }
        waitForIdle()
        onNodeWithTag(sidebarTag(Section.SETTINGS)).assertIsFocused()
        order.reversed().drop(1).forEach { tag ->
            runOnIdle { focus.moveFocus(FocusDirection.Up) }
            waitFocused(tag)
            waitForIdle()
            onNodeWithTag(tag).assertIsDisplayed()
            assertWholeHalo(tag)
        }
    }

    /** Con el foco en la fila de un perfil, que aparezca otro antes (vincular PSN) no se lo pasa a la fila nueva. */
    @Test fun profileRowKeepsFocusWhenAnotherIsAddedBefore() = runDesktopComposeUiTest(1280, 720) {
        var shown by mutableStateOf(listOf(SidebarProfile(Platform.STEAM, "user-steam", null)))
        setContent {
            LogrosTheme {
                AppShell(
                    section = Section.HOME, enabled = all, onSection = {}, profiles = shown, currentProfile = null,
                    onProfile = {}, onAddProfile = {}, sync = synced, onSync = {}, hints = emptyList(),
                ) { Text("contenido") }
            }
        }
        onNodeWithTag(sidebarProfileTag(Platform.STEAM)).requestFocus()
        waitFocused(sidebarProfileTag(Platform.STEAM))
        shown = profiles
        waitForIdle()
        onNodeWithTag(sidebarProfileTag(Platform.STEAM)).assertIsFocused()
        onNodeWithTag(sidebarProfileTag(Platform.PSN)).assertIsNotFocused()
    }

    @Test fun shortWindowKeepsSidebarAndContent() = runComposeUiTest {
        setContent {
            LogrosTheme {
                Box(Modifier.size(800.dp, 480.dp).clipToBounds()) {
                    AppShell(
                        section = Section.HOME, enabled = all, onSection = {}, profiles = profiles,
                        currentProfile = null, onProfile = {}, onAddProfile = {}, sync = synced, onSync = {},
                        hints = listOf(
                            Hint(HintAction.CONFIRM, "Abrir"), Hint(HintAction.BACK, "Atrás"),
                            Hint(HintAction.TABS, "Pestañas"), Hint(HintAction.SYNC, "Sincronizar"),
                        ),
                    ) { Text("contenido") }
                }
            }
        }
        listOf("Inicio", "Juegos", "Ajustes", "Sincronizado hace 2 min").forEach {
            onNodeWithContentDescription(it).assertIsDisplayed()
        }
        onNodeWithText("contenido").assertIsDisplayed()
        onNodeWithText("Pestañas").assertIsDisplayed()
    }

    /** El buscador global flota en el área de contenido y no ocupa espacio en la barra lateral. */
    @Test fun floatingSearchButtonSitsOutsideSidebarAndTriggersSearch() = runDesktopComposeUiTest(960, 540) {
        var searches = 0
        setContent {
            LogrosTheme {
                AppShell(
                    section = Section.HOME, enabled = all, onSection = {}, profiles = profiles,
                    currentProfile = null, onProfile = {}, onAddProfile = {}, sync = synced, onSync = {},
                    hints = emptyList(), onSearch = { searches++ },
                ) { Text("contenido") }
            }
        }
        val searchNode = onNodeWithTag(GLOBAL_SEARCH_TAG).assertIsDisplayed()
        val sidebarBounds = onNodeWithTag(sidebarTag(Section.HOME)).fetchSemanticsNode().boundsInRoot
        val searchBounds = searchNode.fetchSemanticsNode().boundsInRoot
        assertTrue(searchBounds.left > sidebarBounds.right, "la lupa debería flotar fuera de la barra lateral")
        searchNode.performClick()
        waitForIdle()
        assertEquals(1, searches)
    }

    private fun ComposeUiTest.waitFocused(tag: String) =
        waitUntil(timeoutMillis = 10_000) { runCatching { onNodeWithTag(tag).assertIsFocused() }.isSuccess }

    /** El texto de [node] es [expected] y se ve entero (en Skia `isLineEllipsized` no informa del «…»). */
    private fun assertShownWhole(node: SemanticsNodeInteraction, expected: String) {
        node.assertTextEquals(expected).assertIsDisplayed()
        assertEquals(expected.length, textLayout(node).getLineEnd(0, visibleEnd = true), "«$expected» cortado")
    }

    private fun textLayout(node: SemanticsNodeInteraction): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        node.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!.invoke(results)
        return results.single()
    }
}
