package dev.logros.ui.home

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.requestFocus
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
import dev.logros.ui.theme.LogrosTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant

@OptIn(ExperimentalTestApi::class)
class HomeScreenTest {
    private val t0 = Instant.fromEpochMilliseconds(10_000_000)

    private fun newRepo(): SqlAchievementRepository {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        LogrosDatabase.Schema.create(driver)
        return SqlAchievementRepository(LogrosDatabase(driver))
    }

    private fun account(p: Platform) = Account(p, "id-${p.name}", "user-${p.name}", null, emptyMap())
    private val gameKey = GameKey(Platform.PSN, "1")

    private fun seeded(withAlert: Boolean = false) = newRepo().also { repo ->
        runBlocking {
            repo.upsertAccount(account(Platform.PSN))
            repo.upsertAccount(account(Platform.STEAM))
            repo.saveGameSummary(Game(gameKey, "Alfa", null, null, null, null, null), null, t0, Progress(5, 10))
            if (withAlert) repo.setSyncError(Platform.PSN, SyncError(SyncErrorKind.UNAUTHORIZED, "Sesión caducada", t0))
        }
    }

    private fun withScreen(
        repo: SqlAchievementRepository,
        onOpenProfile: (Platform) -> Unit = {},
        onOpenGame: (GameKey) -> Unit = {},
        onRelink: (Platform) -> Unit = {},
        block: ComposeUiTest.() -> Unit,
    ) = runComposeUiTest {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val vm = HomeViewModel(repo, scope)
            setContent { LogrosTheme { HomeScreen(vm, null, onOpenProfile, onOpenGame, onRelink) } }
            block()
        } finally {
            scope.cancel()
        }
    }

    private fun ComposeUiTest.waitForText(text: String) =
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun ComposeUiTest.waitForTag(tag: String) =
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }

    private fun ComposeUiTest.waitFocused(tag: String) =
        waitUntil(timeoutMillis = 10_000) { runCatching { onNodeWithTag(tag).assertIsFocused() }.isSuccess }

    @Test fun showsKpisAndProfiles() {
        withScreen(seeded()) {
            waitForText("Tus perfiles")
            waitForTag(homeRecentTag(gameKey))
            for (t in listOf("Completado medio", "Platinos / 100%", "Completados", "Logros totales", "Jugado recientemente")) {
                onNodeWithText(t).assertExists()
            }
            onNodeWithTag(homeProfileTag(Platform.PSN)).assertExists()
            onNodeWithTag(homeProfileTag(Platform.STEAM)).assertExists()
            onNodeWithText("Alfa").assertExists()
        }
    }

    @Test fun kpisAreInsideTheBanner() {
        withScreen(seeded()) {
            waitForText("Completado medio")
            val banner = onNodeWithTag("home-banner").getUnclippedBoundsInRoot()
            val kpis = onAllNodesWithTag("home-kpi")
            assertEquals(4, kpis.fetchSemanticsNodes().size)
            for (i in 0 until 4) {
                val b = kpis[i].getUnclippedBoundsInRoot()
                assertTrue(b.left >= banner.left && b.right <= banner.right, "kpi $i horizontal: $b vs $banner")
                assertTrue(b.top >= banner.top && b.bottom <= banner.bottom, "kpi $i vertical: $b vs $banner")
            }
        }
    }

    @Test fun clickingProfileOpensIt() {
        var opened: Platform? = null
        withScreen(seeded(), onOpenProfile = { opened = it }) {
            waitForTag(homeProfileTag(Platform.STEAM))
            onNodeWithTag(homeProfileTag(Platform.STEAM)).performClick()
            assertEquals(Platform.STEAM, opened)
        }
    }

    @Test fun clickingRecentOpensGame() {
        var opened: GameKey? = null
        withScreen(seeded(), onOpenGame = { opened = it }) {
            waitForTag(homeRecentTag(gameKey))
            onNodeWithTag(homeRecentTag(gameKey)).performScrollTo().performClick()
            assertEquals(gameKey, opened)
        }
    }

    @Test fun alertRelinkButton() {
        var relinked: Platform? = null
        withScreen(seeded(withAlert = true), onRelink = { relinked = it }) {
            waitForText("Volver a vincular")
            onNodeWithText("Volver a vincular").performScrollTo().performClick()
            assertEquals(Platform.PSN, relinked)
        }
    }

    @Test fun initialFocusOnFirstProfile() {
        withScreen(seeded(withAlert = true)) {
            waitFocused(homeProfileTag(Platform.PSN))
        }
    }

    @Test fun noAccountsShowsHint() {
        withScreen(newRepo()) {
            waitForText("Vincula una cuenta en Cuentas para empezar.")
        }
    }

    @Test fun focusMovesToProfileWhenFocusedAlertDisappears() {
        val repo = seeded(withAlert = true)
        withScreen(repo) {
            waitFocused(homeProfileTag(Platform.PSN))
            onNodeWithText("Volver a vincular").performScrollTo().requestFocus()
            waitUntil(timeoutMillis = 10_000) { runCatching { onNodeWithText("Volver a vincular").assertIsFocused() }.isSuccess }
            runBlocking { repo.clearSyncError(Platform.PSN) }
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Volver a vincular").fetchSemanticsNodes().isEmpty() }
            waitFocused(homeProfileTag(Platform.PSN))
        }
    }

    @Test fun laterEmissionsDoNotStealFocus() {
        val repo = seeded()
        withScreen(repo) {
            waitFocused(homeProfileTag(Platform.PSN))
            onNodeWithTag(homeProfileTag(Platform.STEAM)).requestFocus()
            waitFocused(homeProfileTag(Platform.STEAM))
            runBlocking { repo.setSyncError(Platform.PSN, SyncError(SyncErrorKind.NETWORK, null, t0)) }
            waitForText("Volver a vincular")
            repeat(10) { mainClock.advanceTimeBy(100); waitForIdle() }
            waitFocused(homeProfileTag(Platform.STEAM))
        }
    }
}
