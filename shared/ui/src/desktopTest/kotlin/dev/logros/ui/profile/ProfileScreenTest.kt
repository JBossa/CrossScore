package dev.logros.ui.profile

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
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
import dev.logros.ui.theme.AccentColor
import dev.logros.ui.theme.LogrosTheme
import dev.logros.ui.theme.paletteFor
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

@OptIn(ExperimentalTestApi::class)
class ProfileScreenTest {
    private val t0 = Instant.fromEpochMilliseconds(1_700_000_000_000)

    private fun newRepo(): SqlAchievementRepository {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        LogrosDatabase.Schema.create(driver)
        return SqlAchievementRepository(LogrosDatabase(driver))
    }

    private val steamKey = GameKey(Platform.STEAM, "10")
    private val steamKey2 = GameKey(Platform.STEAM, "11")
    private val psnKey = GameKey(Platform.PSN, "1")
    private val raKey = GameKey(Platform.RETROACHIEVEMENTS, "7")

    private fun account(p: Platform, stats: Map<String, String> = emptyMap()) =
        Account(p, "id-${p.name}", "user-${p.name}", null, stats)

    private fun SqlAchievementRepository.game(key: GameKey, title: String, counts: Progress, at: Instant = t0) = runBlocking {
        saveGameSummary(Game(key, title, null, null, null, null, null), null, at, counts)
    }

    private fun withScreen(
        repo: SqlAchievementRepository,
        platform: Platform,
        onOpenGame: (GameKey) -> Unit = {},
        onPrev: () -> Unit = {},
        onNext: () -> Unit = {},
        onBack: () -> Unit = {},
        block: ComposeUiTest.() -> Unit,
    ) = runComposeUiTest {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val vm = ProfileViewModel(repo, platform, scope, TimeZone.UTC)
            setContent { LogrosTheme { ProfileScreen(vm, null, onOpenGame, onPrev, onNext, onBack) } }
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

    private fun steamRepo() = newRepo().also { repo ->
        runBlocking {
            repo.upsertAccount(
                account(Platform.STEAM, mapOf("level" to "42", "xpNeeded" to "300", "badgeCount" to "17")),
            )
        }
        repo.game(steamKey, "Alfa", Progress(10, 10))
        repo.game(steamKey2, "Beta", Progress(2, 10), t0 - 1.hours)
    }

    @Test fun steamProfileShowsLevelBadgesAndShowcase() {
        withScreen(steamRepo(), Platform.STEAM) {
            waitForText(ACTIVITY_TITLE)
            waitForTag(profileActivityTag(steamKey))
            onNodeWithText("42").assertExists()
            onNodeWithText("300 XP para el 43").assertExists()
            onNodeWithText("Insignias · 17").assertExists()
            onNodeWithText(SHOWCASE_TITLE).assertExists()
            onNodeWithTag(profileShowcaseTag(steamKey)).assertExists()
            onNodeWithTag(profileActivityTag(steamKey2)).assertExists()
        }
    }

    @Test fun psnProfileShowsLevelAndTrophies() {
        val repo = newRepo()
        runBlocking {
            repo.upsertAccount(
                account(
                    Platform.PSN,
                    mapOf("level" to "12", "levelProgress" to "40", "platinum" to "3", "gold" to "5", "silver" to "7", "bronze" to "9"),
                ),
            )
        }
        repo.game(psnKey, "Gamma", Progress(1, 4))
        withScreen(repo, Platform.PSN) {
            waitForText(TROPHIES_TITLE)
            onNodeWithText("12").assertExists()
            onNodeWithText("40% para el 13").assertExists()
            onNodeWithText("● 3").assertExists()
            onNodeWithText("● 9").assertExists()
            waitForTag(profileActivityTag(psnKey))
        }
    }

    @Test fun raProfileShowsBeaten() {
        val repo = newRepo()
        runBlocking { repo.upsertAccount(account(Platform.RETROACHIEVEMENTS, mapOf("TotalPoints" to "1500"))) }
        repo.game(raKey, "Delta", Progress(1, 4))
        withScreen(repo, Platform.RETROACHIEVEMENTS) {
            waitForText("Terminados (beaten): 0")
            onNodeWithText("Puntos (hardcore)").assertExists()
        }
    }

    @Test fun pageDownCallsNextPlatform() {
        var next = 0
        var prev = 0
        var back = 0
        withScreen(steamRepo(), Platform.STEAM, onPrev = { prev++ }, onNext = { next++ }, onBack = { back++ }) {
            waitFocused(profileActivityTag(steamKey))
            onNodeWithTag(profileActivityTag(steamKey)).performKeyInput { pressKey(Key.PageDown) }
            assertEquals(1, next)
            onNodeWithTag(profileActivityTag(steamKey)).performKeyInput { pressKey(Key.PageUp) }
            assertEquals(1, prev)
            onNodeWithTag(profileActivityTag(steamKey)).performKeyInput { pressKey(Key.Escape) }
            assertEquals(1, back)
        }
    }

    @Test fun clickingActivityOpensGame() {
        var opened: GameKey? = null
        withScreen(steamRepo(), Platform.STEAM, onOpenGame = { opened = it }) {
            waitForTag(profileActivityTag(steamKey2))
            onNodeWithTag(profileActivityTag(steamKey2)).performClick()
            assertEquals(steamKey2, opened)
        }
    }

    @Test fun initialFocusOnFirstActivity() {
        withScreen(steamRepo(), Platform.STEAM) {
            waitFocused(profileActivityTag(steamKey))
        }
    }

    @Test fun profileWithoutGamesKeepsFocus() {
        val repo = newRepo()
        runBlocking { repo.upsertAccount(account(Platform.XBOX, mapOf("gamerscore" to "100"))) }
        withScreen(repo, Platform.XBOX) {
            waitFocused("profile-left")
            repeat(5) { mainClock.advanceTimeBy(100); waitForIdle() }
            onNodeWithTag("profile-left").assertIsFocused()
        }
    }

    @Test fun leftColumnCardsAreReachableInShortWindow() = runComposeUiTest {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val vm = ProfileViewModel(steamRepo(), Platform.STEAM, scope, TimeZone.UTC)
            lateinit var focus: androidx.compose.ui.focus.FocusManager
            setContent {
                LogrosTheme {
                    focus = LocalFocusManager.current
                    Box(Modifier.size(960.dp, 360.dp)) { ProfileScreen(vm, null, {}, {}, {}, {}) }
                }
            }
            waitFocused(profileActivityTag(steamKey))
            onNodeWithTag("profile-left").requestFocus()
            waitFocused("profile-left")
            repeat(4) {
                if (runCatching { onNodeWithTag("profile-left-stats").assertIsFocused() }.isFailure) {
                    focus.moveFocus(FocusDirection.Down)
                    waitForIdle()
                }
            }
            onNodeWithTag("profile-left-stats").assertIsFocused()
            onNodeWithTag("profile-left-stats").assertIsDisplayed()
        } finally {
            scope.cancel()
        }
    }

    @Test fun noGamesFallbackIsASingleStop() = runComposeUiTest {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val repo = newRepo()
            runBlocking { repo.upsertAccount(account(Platform.XBOX, mapOf("gamerscore" to "100"))) }
            val vm = ProfileViewModel(repo, Platform.XBOX, scope, TimeZone.UTC)
            lateinit var focus: androidx.compose.ui.focus.FocusManager
            setContent {
                LogrosTheme(dark = true) {
                    focus = LocalFocusManager.current
                    ProfileScreen(vm, null, {}, {}, {}, {})
                }
            }
            waitFocused("profile-left")
            // Sin una segunda parada oculta en la misma tarjeta, el siguiente foco es la tarjeta de estadisticas.
            focus.moveFocus(FocusDirection.Down)
            waitForIdle()
            onNodeWithTag("profile-left-stats").assertIsFocused()
            // Y el halo se dibuja en la tarjeta de respaldo enfocada al inicio.
            focus.moveFocus(FocusDirection.Up)
            waitForIdle()
            onNodeWithTag("profile-left").assertIsFocused()
            val line = paletteFor(dark = true, accent = AccentColor.MORADO).accentLine
            fun accentPixels(): Int {
                val img = onNodeWithTag("profile-left").captureToImage().toPixelMap()
                var accent = 0
                for (x in 0 until img.width) for (y in 0 until img.height) {
                    val c = img[x, y]
                    if (abs(c.red - line.red) < 0.05f && abs(c.green - line.green) < 0.05f && abs(c.blue - line.blue) < 0.05f) accent++
                }
                return accent
            }
            val focused = accentPixels()
            runOnIdle { focus.clearFocus() }
            waitForIdle()
            val unfocused = accentPixels()
            assertTrue(focused > unfocused + 300, "sin halo de foco: $focused vs $unfocused pixeles del borde de foco")
        } finally {
            scope.cancel()
        }
    }
}
