package dev.logros.ui.shell

import androidx.compose.material3.Text
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import dev.logros.core.model.Platform
import dev.logros.ui.design.platformTagTestTag
import dev.logros.ui.nav.Section
import dev.logros.ui.theme.LogrosTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class SidebarTest {
    private val psn = SidebarProfile(Platform.PSN, "user-psn", null)
    private val steam = SidebarProfile(Platform.STEAM, "user-steam", null)
    private val synced = SidebarSync("Sincronizado hace 3 min", SyncDot.OK)

    private class Calls {
        val sections = mutableListOf<Section>()
        val profiles = mutableListOf<Platform>()
        var adds = 0
        var syncs = 0
    }

    private fun ComposeUiTest.shell(
        calls: Calls = Calls(),
        section: Section = Section.HOME,
        profiles: List<SidebarProfile> = listOf(psn, steam),
        currentProfile: Platform? = null,
    ) = setContent {
        LogrosTheme {
            AppShell(
                section = section, enabled = Section.entries.toSet(), onSection = { calls.sections += it },
                profiles = profiles, currentProfile = currentProfile, onProfile = { calls.profiles += it },
                onAddProfile = { calls.adds++ }, sync = synced, onSync = { calls.syncs++ }, hints = emptyList(),
            ) { Text("contenido") }
        }
    }

    /** Barra expandida (escritorio): logo, secciones, perfiles, «Agregar perfil», sincronización y Ajustes. */
    @Test fun expandedShowsLabelsProfilesAndSync() = runDesktopComposeUiTest(1280, 720) {
        val calls = Calls()
        shell(calls)
        listOf(
            "CrossScore", "Inicio", "Juegos", "Backlog", "Tier lists", "Estadísticas", "Perfiles", "user-psn", "user-steam", "Agregar perfil",
            "Sincronizado hace 3 min", "Ajustes",
        ).forEach { onNodeWithText(it).assertIsDisplayed() }
        onNodeWithTag(sidebarProfileTag(Platform.STEAM)).performClick()
        onNodeWithText("Ajustes").performClick()
        onNodeWithTag(SIDEBAR_SYNC_TAG).performClick()
        onNodeWithTag(SIDEBAR_ADD_PROFILE_TAG).performClick()
        waitForIdle()
        assertEquals(listOf(Platform.STEAM), calls.profiles)
        assertEquals(listOf(Section.SETTINGS), calls.sections)
        assertEquals(1, calls.syncs)
        assertEquals(1, calls.adds)
    }

    /** Riel (la Thor): sin logo, destinos etiquetados y accesibles con el mando. */
    @Test fun railItemsHaveDescriptionsAndAreFocusable() = runDesktopComposeUiTest(960, 540) {
        shell()
        onAllNodesWithContentDescription("CrossScore").assertCountEquals(0)
        listOf("Inicio", "Juegos", "Backlog", "Tier lists", "Estadísticas", "Ajustes").forEach {
            onNodeWithText(it).assertIsDisplayed()
        }
        listOf("Perfiles", "Agregar perfil", "user-psn").forEach {
            onAllNodesWithText(it).assertCountEquals(0)
        }
        listOf("Inicio", "Juegos", "Backlog", "Tier lists", "Estadísticas", "Agregar perfil", "Ajustes", "user-psn", "user-steam", "Sincronizado hace 3 min")
            .forEach { description ->
                onNodeWithContentDescription(description).requestFocus()
                waitUntil(timeoutMillis = 10_000) {
                    runCatching { onNodeWithContentDescription(description).assertIsFocused() }.isSuccess
                }
                onNodeWithContentDescription(description).assertIsDisplayed()
            }
    }

    /** En una pantalla baja el riel se desplaza: el último perfil se trae a la vista y Ajustes sigue fijo abajo. */
    @Test fun shortRailScrollsToFocusedProfile() = runDesktopComposeUiTest(960, 360) {
        val allFour = Platform.entries.map { SidebarProfile(it, "user-${it.name}", null) }
        shell(profiles = allFour)
        val last = sidebarProfileTag(Platform.entries.last())
        onNodeWithTag(last).requestFocus()
        waitUntil(timeoutMillis = 10_000) { runCatching { onNodeWithTag(last).assertIsFocused() }.isSuccess }
        waitForIdle()
        onNodeWithTag(last).assertIsDisplayed()
        val settings = onNodeWithTag(sidebarTag(Section.SETTINGS)).assertIsDisplayed().getBoundsInRoot()
        val profile = onNodeWithTag(last).getBoundsInRoot()
        assertTrue(profile.bottom <= settings.top, "el perfil enfocado queda bajo Ajustes: $profile / $settings")
    }

    @Test fun noProfilesShowsOnlyAddProfile() = runDesktopComposeUiTest(1280, 720) {
        shell(profiles = emptyList())
        onNodeWithText("Perfiles").assertIsDisplayed()
        onNodeWithTag(SIDEBAR_ADD_PROFILE_TAG).assertIsDisplayed()
        Platform.entries.forEach { onAllNodesWithTag(sidebarProfileTag(it)).assertCountEquals(0) }
    }

    @Test fun allFourProfilesLinkedHidesAddProfileButton() = runDesktopComposeUiTest(1280, 720) {
        val allFour = Platform.entries.map { SidebarProfile(it, "user-${it.name}", null) }
        shell(profiles = allFour)
        onAllNodesWithTag(SIDEBAR_ADD_PROFILE_TAG).assertCountEquals(0)
        onAllNodesWithText("Agregar perfil").assertCountEquals(0)
    }

    /** Un usuario larguísimo se corta con «…» dentro de su fila y la insignia de la plataforma se sigue viendo. */
    @Test fun longUsernameKeepsBadgeVisible() = runDesktopComposeUiTest(1280, 720) {
        val long = "u".repeat(80)
        shell(profiles = listOf(SidebarProfile(Platform.STEAM, long, null)))
        val badge = onNodeWithTag(platformTagTestTag(Platform.STEAM), useUnmergedTree = true).assertIsDisplayed().getBoundsInRoot()
        val row = onNodeWithTag(sidebarProfileTag(Platform.STEAM)).assertIsDisplayed().getBoundsInRoot()
        assertTrue(badge.right <= row.right && badge.left >= row.left, "insignia fuera de su fila: $badge en $row")
        val name = textLayout(onNodeWithText(long, useUnmergedTree = true))
        assertTrue(name.getLineEnd(0, visibleEnd = true) < long.length, "usuario sin cortar")
    }

    @Test fun selectedProfileRowIsMarked() = runDesktopComposeUiTest(1280, 720) {
        shell(section = Section.PROFILES, currentProfile = Platform.STEAM)
        onNodeWithTag(sidebarProfileTag(Platform.STEAM)).assert(selected(true))
        onNodeWithTag(sidebarProfileTag(Platform.PSN)).assert(selected(false))
        listOf(Section.HOME, Section.GAMES, Section.BACKLOG, Section.TIER_LISTS, Section.STATS, Section.SETTINGS).forEach {
            onNodeWithTag(sidebarTag(it)).assert(selected(false))
        }
    }

    /** El perfil abierto fuera de la sección Perfiles (desde el Inicio) no marca su fila: manda la sección. */
    @Test fun sectionItemIsMarkedOutsideProfiles() = runDesktopComposeUiTest(1280, 720) {
        shell(section = Section.GAMES, currentProfile = Platform.STEAM)
        onNodeWithTag(sidebarTag(Section.GAMES)).assert(selected(true))
        onNodeWithTag(sidebarTag(Section.HOME)).assert(selected(false))
        onNodeWithTag(sidebarProfileTag(Platform.STEAM)).assert(selected(false))
    }

    /** Justo en el umbral la barra se expande; un dp menos y es el riel. */
    @Test fun expandsFromThreshold() {
        runDesktopComposeUiTest(SIDEBAR_EXPANDED_MIN_WIDTH_DP, 600) {
            shell()
            onNodeWithText("Inicio").assertIsDisplayed()
        }
        runDesktopComposeUiTest(SIDEBAR_EXPANDED_MIN_WIDTH_DP - 1, 600) {
            shell()
            onNodeWithText("Inicio").assertIsDisplayed()
            onAllNodesWithText("Perfiles").assertCountEquals(0)
            onNodeWithContentDescription("Inicio").assertIsDisplayed()
        }
    }

    private fun selected(value: Boolean) = SemanticsMatcher.expectValue(SemanticsProperties.Selected, value)

    private fun textLayout(node: androidx.compose.ui.test.SemanticsNodeInteraction): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        node.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!.invoke(results)
        return results.single()
    }
}
