package dev.logros.ui.shell

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.logros.core.metrics.Progress
import dev.logros.core.model.Account
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.data.db.LogrosDatabase
import dev.logros.data.repo.SqlAchievementRepository
import dev.logros.data.repo.SyncError
import dev.logros.data.repo.SyncErrorKind
import dev.logros.data.secrets.InMemorySecretStore
import dev.logros.data.sync.SyncEngine
import dev.logros.ui.AppContent
import dev.logros.ui.games.gameRowTag
import dev.logros.ui.home.homeProfileTag
import dev.logros.ui.home.homeRecentTag
import dev.logros.ui.profile.profileActivityTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.requestFocus
import kotlin.time.Duration.Companion.hours
import dev.logros.ui.nav.Dest
import dev.logros.ui.nav.Navigator
import dev.logros.ui.nav.Section
import dev.logros.ui.settings.settingsModeTag
import dev.logros.ui.theme.ThemeMode
import androidx.compose.ui.semantics.getOrNull
import dev.logros.ui.theme.LogrosTheme
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

@OptIn(ExperimentalTestApi::class)
class AppNavigationTest {
    private val t0 = Instant.fromEpochMilliseconds(10_000_000)
    private val alfa = GameKey(Platform.PSN, "1")
    private val beta = GameKey(Platform.PSN, "2")

    private fun account(p: Platform) = Account(p, "id-${p.name}", "user-${p.name}", null, emptyMap())

    private fun withApp(
        withAlert: Boolean = false,
        block: ComposeUiTest.(SqlAchievementRepository, Navigator) -> Unit,
    ) = runComposeUiTest {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        LogrosDatabase.Schema.create(driver)
        val repo = SqlAchievementRepository(LogrosDatabase(driver))
        runBlocking {
            repo.upsertAccount(account(Platform.PSN))
            repo.upsertAccount(account(Platform.STEAM))
            repo.saveGameSummary(Game(alfa, "Alfa", null, null, null, null, null), null, t0, Progress(5, 10))
            repo.saveGameSummary(Game(beta, "Beta", null, null, null, null, null), null, t0 - 1.hours, Progress(1, 10))
            if (withAlert) repo.setSyncError(Platform.PSN, SyncError(SyncErrorKind.UNAUTHORIZED, "Sesión caducada", t0))
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val http = HttpClient(MockEngine { respondError(HttpStatusCode.NotFound) })
        val navigator = Navigator(Dest.Home)
        try {
            setContent {
                LogrosTheme {
                    AppContent(
                        repo = repo, engine = SyncEngine({ emptyList() }, repo), secrets = InMemorySecretStore(),
                        http = http, appScope = scope, cache = null, navigator = navigator,
                    )
                }
            }
            block(repo, navigator)
        } finally {
            scope.cancel()
            http.close()
        }
    }

    private fun ComposeUiTest.waitDest(navigator: Navigator, d: Dest) =
        waitUntil(timeoutMillis = 10_000) { navigator.current.value == d }

    private fun ComposeUiTest.waitAnyFocus() =
        waitUntil(timeoutMillis = 10_000) { onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty() }

    private fun ComposeUiTest.waitFocused(tag: String) =
        waitUntil(timeoutMillis = 10_000) { runCatching { onNodeWithTag(tag).assertIsFocused() }.isSuccess }

    private fun ComposeUiTest.pressBack() = onNode(isFocused()).performKeyInput { pressKey(Key.Escape) }

    private fun ComposeUiTest.nextSection() =
        onNode(isFocused()).performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.PageDown) } }

    private fun ComposeUiTest.prevSection() =
        onNode(isFocused()).performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.PageUp) } }

    private fun ComposeUiTest.waitSelected(tag: String, selected: Boolean) = waitUntil(timeoutMillis = 10_000) {
        runCatching { onNodeWithTag(tag).assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, selected)) }
            .isSuccess
    }

    /** Inicio, Juegos o Ajustes desde la barra lateral (Perfiles no tiene elemento: [openProfilesSection]). */
    private fun ComposeUiTest.openSection(s: Section) {
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(sidebarTag(s)).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag(sidebarTag(s)).performClick()
    }

    /** A la sección Perfiles se llega con L2/R2 (aquí Ctrl+AvPág desde Juegos). */
    private fun ComposeUiTest.openProfilesSection(navigator: Navigator) {
        openSection(Section.GAMES)
        waitUntil(timeoutMillis = 10_000) { navigator.section.value == Section.GAMES }
        waitAnyFocus()
        nextSection()
        waitUntil(timeoutMillis = 10_000) { navigator.section.value == Section.PROFILES }
    }

    private fun ComposeUiTest.openProfile(navigator: Navigator, p: Platform) {
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(homeProfileTag(p)).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag(homeProfileTag(p)).performClick()
        waitDest(navigator, Dest.Profile(p))
        waitAnyFocus()
    }

    @Test fun startsOnHome() = withApp { _, nav ->
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Tus perfiles").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(Dest.Home, nav.current.value)
    }

    @Test fun profileCardOpensProfileAndBackReturnsHome() = withApp { _, nav ->
        openProfile(nav, Platform.STEAM)
        onNode(isFocused()).performKeyInput { pressKey(Key.Escape) }
        waitDest(nav, Dest.Home)
    }

    @Test fun pageDownMovesToNextLinkedProfile() = withApp { _, nav ->
        openProfile(nav, Platform.PSN)
        onNode(isFocused()).performKeyInput { pressKey(Key.PageDown) }
        waitDest(nav, Dest.Profile(Platform.STEAM))
        // Sustituye, no apila: B desde el segundo perfil vuelve al Inicio.
        waitAnyFocus()
        onNode(isFocused()).performKeyInput { pressKey(Key.Escape) }
        waitDest(nav, Dest.Home)
    }

    @Test fun unlinkWhileOnProfileReturnsHome() = withApp { repo, nav ->
        openProfile(nav, Platform.STEAM)
        runBlocking { repo.clearPlatform(Platform.STEAM) }
        waitDest(nav, Dest.Home)
    }

    @Test fun relinkAlertOpensLinkScreen() = withApp(withAlert = true) { _, nav ->
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Volver a vincular").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Volver a vincular").performScrollTo().performClick()
        waitDest(nav, Dest.LinkPsn)
    }

    /** Tras vincular desde el Inicio la app salta a Ajustes (como onLinked); al volver al Inicio no queda el formulario. */
    @Test fun relinkFromHomeThenLinkedLeavesHomeOnRoot() = withApp(withAlert = true) { _, nav ->
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Volver a vincular").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Volver a vincular").performScrollTo().performClick()
        waitDest(nav, Dest.LinkPsn)
        runOnIdle { nav.switchTo(Dest.Settings) }
        waitDest(nav, Dest.Settings)
        openSection(Section.HOME)
        waitUntil(timeoutMillis = 10_000) { nav.section.value == Section.HOME }
        assertEquals(Dest.Home, nav.current.value)
    }

    /** Un juego de una plataforma desvinculada se quita de las pilas: al volver a esa sección se ve su raíz. */
    @Test fun unlinkPrunesGameOfOtherSection() = withApp { repo, nav ->
        waitAnyFocus()
        openSection(Section.GAMES)
        waitDest(nav, Dest.Games)
        runOnIdle { nav.push(Dest.GameDetail(alfa)) }
        waitDest(nav, Dest.GameDetail(alfa))
        openSection(Section.HOME)
        waitDest(nav, Dest.Home)
        runBlocking { repo.clearPlatform(Platform.PSN) }
        waitUntil(timeoutMillis = 10_000) { nav.stackOf(Section.GAMES) == listOf<Dest>(Dest.Games) }
        openSection(Section.GAMES)
        waitDest(nav, Dest.Games)
    }

    @Test fun backAtProfilesSectionRootDoesNothing() = withApp { _, nav ->
        // Perfil abierto desde su fila de la barra lateral: es la raíz de la sección Perfiles y B no hace nada (no
        // sale de la sección).
        waitUntil(timeoutMillis = 10_000) {
            onAllNodesWithTag(sidebarProfileTag(Platform.PSN)).fetchSemanticsNodes().isNotEmpty()
        }
        onNodeWithTag(sidebarProfileTag(Platform.PSN)).performClick()
        waitDest(nav, Dest.Profile(Platform.PSN))
        assertEquals(listOf<Dest>(Dest.Profile(Platform.PSN)), nav.stackOf(Section.PROFILES))
        waitAnyFocus()
        pressBack()
        waitForIdle()
        assertEquals(Dest.Profile(Platform.PSN), nav.current.value)
        assertEquals(Section.PROFILES, nav.section.value)
    }

    @Test fun backFromGameOpenedOnHomeReturnsFocusToItsTile() = withApp { _, nav ->
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(homeRecentTag(beta)).fetchSemanticsNodes().isNotEmpty() }
        waitFocused(homeProfileTag(Platform.PSN))
        onNodeWithTag(homeRecentTag(beta)).performScrollTo().requestFocus()
        waitFocused(homeRecentTag(beta))
        onNodeWithTag(homeRecentTag(beta)).performClick()
        waitDest(nav, Dest.GameDetail(beta))
        waitAnyFocus()
        pressBack()
        waitDest(nav, Dest.Home)
        waitFocused(homeRecentTag(beta))
        onNodeWithTag(homeRecentTag(beta)).assertIsDisplayed()
    }

    @Test fun backFromProfileReturnsFocusToItsCard() = withApp { _, nav ->
        waitFocused(homeProfileTag(Platform.PSN))
        onNodeWithTag(homeProfileTag(Platform.STEAM)).requestFocus()
        waitFocused(homeProfileTag(Platform.STEAM))
        openProfile(nav, Platform.STEAM)
        pressBack()
        waitDest(nav, Dest.Home)
        waitFocused(homeProfileTag(Platform.STEAM))
    }

    @Test fun backFromGameOpenedOnProfileReturnsFocusToItsRow() = withApp { _, nav ->
        openProfile(nav, Platform.PSN)
        waitFocused(profileActivityTag(alfa))
        onNodeWithTag(profileActivityTag(beta)).requestFocus()
        waitFocused(profileActivityTag(beta))
        onNodeWithTag(profileActivityTag(beta)).performClick()
        waitDest(nav, Dest.GameDetail(beta))
        waitAnyFocus()
        pressBack()
        waitDest(nav, Dest.Profile(Platform.PSN))
        waitFocused(profileActivityTag(beta))
        // Y B sigue volviendo al Inicio, donde se abrió el perfil.
        pressBack()
        waitDest(nav, Dest.Home)
        waitFocused(homeProfileTag(Platform.PSN))
    }

    @Test fun switchingSectionsKeepsHomeFocus() = withApp { _, nav ->
        waitFocused(homeProfileTag(Platform.PSN))
        onNodeWithTag(homeProfileTag(Platform.STEAM)).requestFocus()
        waitFocused(homeProfileTag(Platform.STEAM))
        nextSection()
        waitDest(nav, Dest.Games)
        waitAnyFocus()
        prevSection()
        waitDest(nav, Dest.Home)
        waitFocused(homeProfileTag(Platform.STEAM))
    }

    @Test fun sectionRemembersOpenGame() = withApp { _, nav ->
        waitAnyFocus()
        nextSection()
        waitDest(nav, Dest.Games)
        runOnIdle { nav.push(Dest.GameDetail(alfa)) }
        waitDest(nav, Dest.GameDetail(alfa))
        waitAnyFocus()
        nextSection()
        waitDest(nav, Dest.Profile(Platform.PSN))
        waitAnyFocus()
        prevSection()
        waitDest(nav, Dest.GameDetail(alfa))
    }

    @Test fun leavingSectionDiscardsLinkFlow() = withApp(withAlert = true) { _, nav ->
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Volver a vincular").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Volver a vincular").performScrollTo().performClick()
        waitDest(nav, Dest.LinkPsn)
        waitAnyFocus()
        nextSection()
        waitDest(nav, Dest.Games)
        waitAnyFocus()
        prevSection()
        waitDest(nav, Dest.Home)
    }

    /** El foco en Cuentas es de un solo uso: otra entrada a Ajustes empieza por el modo elegido. */
    @Test fun settingsEntryFocusesAccountsOnlyAfterLinkScreen() = withApp { _, nav ->
        openSection(Section.SETTINGS)
        waitFocused(settingsModeTag(ThemeMode.SYSTEM))
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Vincular").fetchSemanticsNodes().isNotEmpty() }
        onAllNodesWithText("Vincular")[0].performScrollTo().performClick()
        waitDest(nav, Dest.LinkRa)
        waitAnyFocus()
        pressBack()
        waitDest(nav, Dest.Settings)
        waitUntil(timeoutMillis = 10_000) {
            onAllNodes(isFocused()).fetchSemanticsNodes().firstOrNull()
                ?.config?.getOrNull(SemanticsProperties.Text)?.map { it.text } == listOf("Vincular")
        }
        openSection(Section.GAMES)
        waitDest(nav, Dest.Games)
        waitAnyFocus()
        openSection(Section.SETTINGS)
        waitDest(nav, Dest.Settings)
        waitFocused(settingsModeTag(ThemeMode.SYSTEM))
    }

    @Test fun gamesSectionRemembersFocusedRow() = withApp { _, nav ->
        waitAnyFocus()
        nextSection()
        waitDest(nav, Dest.Games)
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(gameRowTag(beta)).fetchSemanticsNodes().isNotEmpty() }
        waitAnyFocus()
        // Enfocada sin abrirla.
        onNodeWithTag(gameRowTag(beta)).requestFocus()
        waitFocused(gameRowTag(beta))
        prevSection()
        waitDest(nav, Dest.Home)
        // Un juego abierto desde el Inicio no mueve la lista de Juegos.
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(homeRecentTag(alfa)).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag(homeRecentTag(alfa)).performScrollTo().performClick()
        waitDest(nav, Dest.GameDetail(alfa))
        waitAnyFocus()
        pressBack()
        waitDest(nav, Dest.Home)
        waitAnyFocus()
        nextSection()
        waitDest(nav, Dest.Games)
        waitFocused(gameRowTag(beta))
    }

    /** La barra marca la sección actual (también con un juego abierto encima) y, en Perfiles, la fila del perfil. */
    @Test fun sidebarFollowsScreenAndSection() = withApp { _, nav ->
        waitSelected(sidebarTag(Section.HOME), true)
        openSection(Section.GAMES)
        waitDest(nav, Dest.Games)
        waitSelected(sidebarTag(Section.GAMES), true)
        waitSelected(sidebarTag(Section.HOME), false)
        runOnIdle { nav.push(Dest.GameDetail(alfa)) }
        waitDest(nav, Dest.GameDetail(alfa))
        waitSelected(sidebarTag(Section.GAMES), true)
        waitAnyFocus()
        nextSection()
        waitDest(nav, Dest.Profile(Platform.PSN))
        waitSelected(sidebarProfileTag(Platform.PSN), true)
        waitSelected(sidebarProfileTag(Platform.STEAM), false)
        waitSelected(sidebarTag(Section.GAMES), false)
    }

    @Test fun profilesSectionSkipsUnlinkedPlatform() = withApp { repo, nav ->
        openProfilesSection(nav)
        waitDest(nav, Dest.Profile(Platform.PSN))
        openSection(Section.HOME)
        waitDest(nav, Dest.Home)
        runBlocking { repo.clearPlatform(Platform.PSN) }
        // Hasta que el Inicio no quita la tarjeta de PSN, la app aún no sabe que se desvinculó.
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(homeProfileTag(Platform.PSN)).fetchSemanticsNodes().isEmpty() }
        openProfilesSection(nav)
        waitDest(nav, Dest.Profile(Platform.STEAM))
    }
}
