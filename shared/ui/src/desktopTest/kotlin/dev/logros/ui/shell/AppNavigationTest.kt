package dev.logros.ui.shell

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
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
import dev.logros.ui.home.homeProfileTag
import dev.logros.ui.home.homeRecentTag
import dev.logros.ui.profile.profileActivityTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.requestFocus
import kotlin.time.Duration.Companion.hours
import dev.logros.ui.nav.Dest
import dev.logros.ui.nav.Navigator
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

    @Test fun backOnProfileAtStackRootGoesHome() = withApp { _, nav ->
        // Perfil abierto desde el riel: no hay nada debajo en la pila, y B ("Inicio") lleva al Inicio (R11).
        nav.switchTo(Dest.Profile(Platform.PSN))
        waitAnyFocus()
        onNode(isFocused()).performKeyInput { pressKey(Key.Escape) }
        waitDest(nav, Dest.Home)
        assertEquals(false, nav.canGoBack)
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

    @Test fun railNavigationKeepsTheDocumentedInitialFocus() = withApp { _, nav ->
        waitFocused(homeProfileTag(Platform.PSN))
        onNodeWithTag(homeProfileTag(Platform.STEAM)).requestFocus()
        waitFocused(homeProfileTag(Platform.STEAM))
        // Tarea 7: ya no hay riel (que limpiaba el foco recordado) y el dock aún no está cableado; la Tarea 8 sustituye
        // esta prueba por switchingSectionsKeepsHomeFocus. Mientras, ir y volver con el navegador (switchTo, que no
        // pasa por AppContent) conserva el foco recordado del Inicio.
        runOnIdle { nav.switchTo(Dest.Games) }
        waitDest(nav, Dest.Games)
        waitAnyFocus()
        runOnIdle { nav.switchTo(Dest.Home) }
        waitDest(nav, Dest.Home)
        waitFocused(homeProfileTag(Platform.STEAM))
    }
}
