package dev.logros.ui.games

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import dev.logros.core.metrics.Progress
import dev.logros.core.model.Achievement
import dev.logros.core.model.AchievementGroup
import dev.logros.core.model.AchievementKey
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.Tier
import dev.logros.core.model.UNKNOWN_UNLOCK_TIME
import dev.logros.core.model.Unlock
import dev.logros.core.rust.testing.openTestCore
import dev.logros.data.repo.AchievementRepository
import dev.logros.ui.games.parts.DETAIL_HIDE_BUTTON_TAG
import dev.logros.ui.games.parts.DETAIL_PANEL_TAG
import dev.logros.ui.games.parts.DETAIL_REVEAL_BUTTON_TAG
import dev.logros.ui.games.parts.DETAIL_SHEET_TAG
import dev.logros.ui.nav.Section
import dev.logros.ui.shell.AppShell
import dev.logros.ui.shell.NEVER_SYNCED_TEXT
import dev.logros.ui.shell.SidebarSync
import dev.logros.ui.shell.SyncDot
import dev.logros.ui.shell.sidebarTag
import dev.logros.ui.theme.LogrosTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant

@OptIn(ExperimentalTestApi::class)
class GameDetailScreenTest {
    private val psn = GameKey(Platform.PSN, "NPWR1")

    private fun ach(id: String, group: String, order: Int, tier: Tier, percent: Double?, hidden: Boolean = false) =
        Achievement(AchievementKey(psn, id), group, "name-$id", "desc-$id", null, tier, null, percent, hidden, order)

    private val plat = ach("plat", "base", 0, Tier.PLATINUM, 4.1)
    private val gold = ach("gold", "base", 1, Tier.GOLD, 30.0)
    private val silver = ach("silver", "base", 2, Tier.SILVER, 60.0, hidden = true)
    private val bronze = ach("bronze", "base", 3, Tier.BRONZE, null)
    private val dlc1 = ach("dlc1", "001", 4, Tier.GOLD, 2.0)
    private val dlc2 = ach("dlc2", "001", 5, Tier.BRONZE, 50.0)

    private val platAt = Instant.parse("2026-08-17T12:38:00Z")
    private val goldAt = Instant.parse("2026-08-01T10:00:00Z")
    private val dlcAt = Instant.parse("2026-07-26T10:00:00Z")

    private fun unlock(a: Achievement, at: Instant) = Unlock(a.key, at, null)

    private suspend fun seed(
        repo: AchievementRepository,
        achievements: List<Achievement> = listOf(plat, gold, silver, bronze, dlc1, dlc2),
        unlocks: List<Unlock> = listOf(
            unlock(plat, platAt), unlock(gold, goldAt), unlock(bronze, UNKNOWN_UNLOCK_TIME), unlock(dlc1, dlcAt),
        ),
        withDetail: Boolean = true,
    ) {
        val game = Game(psn, "Dark Souls", null, null, "PS4", null, null)
        if (withDetail) {
            repo.saveGameDetail(
                game,
                listOf(AchievementGroup(psn, "base", "Base", true), AchievementGroup(psn, "001", "Artorias", false)),
                achievements, unlocks, Instant.fromEpochMilliseconds(5_000_000), null,
            )
        } else {
            repo.saveGameSummary(game, null, Instant.fromEpochMilliseconds(5_000_000))
        }
    }

    private fun saveDetail(
        repo: AchievementRepository,
        unlocks: List<Unlock> = listOf(
            unlock(plat, platAt), unlock(gold, goldAt), unlock(bronze, UNKNOWN_UNLOCK_TIME), unlock(dlc1, dlcAt),
        ),
    ) = runBlocking {
        repo.saveGameDetail(
            Game(psn, "Dark Souls", null, null, "PS4", null, null),
            listOf(AchievementGroup(psn, "base", "Base", true), AchievementGroup(psn, "001", "Artorias", false)),
            listOf(plat, gold, silver, bronze, dlc1, dlc2), unlocks, Instant.fromEpochMilliseconds(6_000_000), null,
        )
    }

    /** Un grupo por par (id, filas); el primero es la base. Ids de logro "grupo-i", ninguno ganado. */
    private suspend fun seedManyRows(repo: AchievementRepository, groups: List<Pair<String, Int>>) {
        var order = 0
        val achievements = groups.flatMap { (g, n) -> (0 until n).map { i -> ach("$g-$i", g, order++, Tier.BRONZE, 50.0) } }
        repo.saveGameDetail(
            Game(psn, "Dark Souls", null, null, "PS4", null, null),
            groups.mapIndexed { i, (g, _) -> AchievementGroup(psn, g, "DLC $g", i == 0) },
            achievements, emptyList(), Instant.fromEpochMilliseconds(5_000_000), null,
        )
    }

    private fun withScreen(
        prepare: suspend (AchievementRepository) -> Unit = { seed(it) },
        onBack: () -> Unit = {},
        size: DpSize? = DpSize(960.dp, 540.dp),
        inShell: Boolean = false,
        block: ComposeUiTest.(AchievementRepository) -> Unit,
    ) = openTestCore().use { core ->
        val repo = core.achievements
        runBlocking { prepare(repo) }
        runComposeUiTest {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val vm = GameDetailViewModel(repo, psn, scope, TimeZone.UTC, gamepad = true)
                setContent {
                    LogrosTheme {
                        if (inShell) {
                            AppShell(
                                section = Section.GAMES, enabled = Section.entries.toSet(), onSection = {},
                                profiles = emptyList(), currentProfile = null, onProfile = {}, onAddProfile = {},
                                sync = SidebarSync(NEVER_SYNCED_TEXT, SyncDot.NEVER), onSync = {}, hints = GAME_DETAIL_HINTS,
                            ) { GameDetailScreen(vm, onBack) }
                        } else if (size == null) {
                            GameDetailScreen(vm, onBack)
                        } else {
                            Box(Modifier.size(size)) { GameDetailScreen(vm, onBack) }
                        }
                    }
                }
                block(repo)
            } finally {
                runBlocking { scope.coroutineContext.job.cancelAndJoin() }
            }
        }
    }

    private fun ComposeUiTest.waitForText(text: String) =
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun ComposeUiTest.waitRowFocused(id: String) =
        waitUntil(timeoutMillis = 10_000) {
            runCatching { onNodeWithTag(achievementRowTag(AchievementKey(psn, id))).assertIsFocused() }.isSuccess
        }

    private fun ComposeUiTest.waitFocused(text: String) =
        waitUntil(timeoutMillis = 10_000) { runCatching { onNodeWithText(text).assertIsFocused() }.isSuccess }

    @Test fun initialFocusFirstAchievementAndPanelFollows() {
        withScreen {
            waitRowFocused("plat")
            waitForText("Juego base 3/4")
            waitForText("Artorias 1/2")
            waitForText("name-plat")
            waitForText("17/8/2026 · 12:38 p. m.")
            waitForText("4,1% · Ultra raro")

            onNodeWithTag(achievementRowTag(AchievementKey(psn, "gold"))).requestFocus()
            waitRowFocused("gold")
            waitForText("name-gold")

            onNodeWithTag(achievementRowTag(AchievementKey(psn, "bronze"))).requestFocus()
            waitRowFocused("bronze")
            waitForText("Fecha desconocida")
        }
    }

    @Test fun l1r1SwitchTabsAndFocusFirst() {
        withScreen {
            waitRowFocused("plat")
            waitForText("name-plat")
            onNodeWithTag(achievementRowTag(AchievementKey(psn, "plat"))).performKeyInput { pressKey(Key.PageDown) }
            waitRowFocused("dlc1")
            waitForText("name-dlc1")
            onNodeWithTag(achievementRowTag(AchievementKey(psn, "dlc1"))).performKeyInput { pressKey(Key.PageUp) }
            waitRowFocused("plat")
            waitForText("name-plat")
        }
    }

    @Test fun selectsSortFromMenuAndCyclesWithX() {
        val all = listOf(plat, gold, silver, bronze).map { unlock(it, goldAt) }
        withScreen(prepare = { seed(it, unlocks = all) }) {
            waitForText("Orden: Fecha")
            onNodeWithText("Orden: Fecha").performClick()
            onNodeWithText("Rareza").performClick()
            waitForText("Orden: Rareza")
            onNodeWithText("Orden: Rareza").performKeyInput { pressKey(Key.F2) }
            waitForText("Orden: Tipo")
            onNodeWithText("Ocultar ganados").performClick()
            waitForText(NOTHING_LEFT_TEXT)
            waitFocused("Ocultar ganados")
        }
    }

    @Test fun hiddenAchievementRequiresExplicitRevealAndGlobalToggle() {
        withScreen {
            waitRowFocused("plat")
            val silverTag = achievementRowTag(AchievementKey(psn, "silver"))
            // Hacer clic o activar el logro oculto solo lo selecciona, sin hacer spoiler.
            onNodeWithTag(silverTag).performClick()
            waitRowFocused("silver")
            waitForText("Logro oculto")
            onNodeWithText("name-silver").assertDoesNotExist()

            // Botón explícito en el panel revela y permite volver a ocultar.
            onNodeWithTag(DETAIL_REVEAL_BUTTON_TAG).performClick()
            waitForText("name-silver")
            waitForText("desc-silver")
            onNodeWithTag(DETAIL_HIDE_BUTTON_TAG).performClick()
            waitForText("Logro oculto")
            onNodeWithText("name-silver").assertDoesNotExist()

            // Botón global «Revelar ocultos» / «Ocultar spoilers».
            onNodeWithTag(DETAIL_TOGGLE_HIDDEN_TAG).performClick()
            waitForText("name-silver")
            waitForText("Ocultar spoilers")
            onNodeWithTag(DETAIL_TOGGLE_HIDDEN_TAG).performClick()
            waitForText("Logro oculto")
            waitForText("Revelar ocultos")
        }
    }

    @Test fun detailsSheetOpensWithSelectAndClosesWithB() {
        var backs = 0
        withScreen(onBack = { backs++ }) {
            waitRowFocused("plat")
            onNodeWithTag(achievementRowTag(AchievementKey(psn, "plat"))).performKeyInput { pressKey(Key.F3) }
            waitUntil(timeoutMillis = 10_000) {
                onAllNodesWithTag(DETAIL_SHEET_TAG).fetchSemanticsNodes().isNotEmpty()
            }
            onNodeWithText("Avance en el tiempo").assertIsDisplayed()
            onNodeWithText("Primer logro").assertIsDisplayed()
            onAllNodesWithText("26/7/2026 · 10:00 a. m.").onFirst().assertIsDisplayed()
            onAllNodesWithText("17/8/2026 · 12:38 p. m.").onFirst().assertIsDisplayed()

            onNodeWithText("Cerrar").assertIsFocused().performKeyInput { pressKey(Key.ButtonB) }
            waitUntil(timeoutMillis = 10_000) {
                onAllNodesWithTag(DETAIL_SHEET_TAG).fetchSemanticsNodes().isEmpty()
            }
            assertEquals(0, backs)
            waitRowFocused("plat")

            // Fuera de la hoja, Esc vuelve atrás.
            onNodeWithTag(achievementRowTag(AchievementKey(psn, "plat"))).performKeyInput { pressKey(Key.Escape) }
            waitUntil(timeoutMillis = 10_000) { backs == 1 }
            assertEquals(1, backs)
        }
    }

    @Test fun noDetailShowsMessage() {
        var backs = 0
        withScreen(prepare = { seed(it, withDetail = false) }, onBack = { backs++ }) {
            waitForText(NO_DETAIL_TEXT)
            waitUntil(timeoutMillis = 10_000) {
                runCatching { onNodeWithTag("game-detail-root").assertIsFocused() }.isSuccess
            }
            onNodeWithTag("game-detail-root").performKeyInput { pressKey(Key.Escape) }
            waitUntil(timeoutMillis = 10_000) { backs == 1 }
        }
    }

    @Test fun largeGameKeepsFocusAcrossTabs() {
        withScreen(prepare = { seedManyRows(it, listOf("base" to 300, "001" to 30)) }, size = DpSize(896.dp, 509.dp)) {
            waitRowFocused("base-0")
            onNode(hasScrollToIndexAction()).performScrollToIndex(249)
            waitUntil(timeoutMillis = 10_000) {
                onAllNodesWithTag(achievementRowTag(AchievementKey(psn, "base-249"))).fetchSemanticsNodes().isNotEmpty()
            }
            onNodeWithTag(achievementRowTag(AchievementKey(psn, "base-249"))).requestFocus()
            waitRowFocused("base-249")
            onNodeWithTag(achievementRowTag(AchievementKey(psn, "base-249"))).performKeyInput { pressKey(Key.PageDown) }
            waitRowFocused("001-0")
            onNodeWithTag(achievementRowTag(AchievementKey(psn, "001-0"))).performKeyInput { pressKey(Key.PageUp) }
            waitRowFocused("base-0")
            onNodeWithTag(achievementRowTag(AchievementKey(psn, "base-0"))).assertIsDisplayed()
        }
    }

    @Test fun detailArrivingWhileOpenKeepsFocusAndKeys() {
        var backs = 0
        withScreen(prepare = { seed(it, withDetail = false) }, onBack = { backs++ }) { repo ->
            waitUntil(timeoutMillis = 10_000) {
                runCatching { onNodeWithTag("game-detail-root").assertIsFocused() }.isSuccess
            }
            saveDetail(repo)
            waitRowFocused("plat")
            onNodeWithTag(achievementRowTag(AchievementKey(psn, "plat"))).performKeyInput { pressKey(Key.PageDown) }
            waitRowFocused("dlc1")
            waitForText("name-dlc1")
            onNodeWithTag(achievementRowTag(AchievementKey(psn, "dlc1"))).performKeyInput { pressKey(Key.Escape) }
            waitUntil(timeoutMillis = 10_000) { backs == 1 }
        }
    }

    @Test fun focusedRowDisappearingMovesFocusToNeighbour() {
        val twoEarned = listOf(unlock(plat, platAt), unlock(gold, goldAt))
        withScreen(prepare = { seed(it, unlocks = twoEarned) }) { repo ->
            waitForText("Ocultar ganados")
            onNodeWithText("Ocultar ganados").performClick()
            waitFocused("Ocultar ganados")
            onNodeWithText("Ocultar ganados").performKeyInput { pressKey(Key.PageDown) }
            waitRowFocused("dlc1")
            onNodeWithTag(achievementRowTag(AchievementKey(psn, "dlc1"))).performKeyInput { pressKey(Key.PageUp) }
            waitRowFocused("silver")
            saveDetail(repo, twoEarned + unlock(silver, goldAt))
            waitRowFocused("bronze")
            saveDetail(repo, twoEarned + unlock(silver, goldAt) + unlock(bronze, goldAt))
            waitForText(NOTHING_LEFT_TEXT)
            waitFocused("Ocultar ganados")
        }
    }

    @Test fun twoQuickNextTabPressesLandOnTheLastTab() {
        withScreen(prepare = { seedManyRows(it, listOf("base" to 3, "001" to 3, "002" to 3)) }) {
            waitRowFocused("base-0")
            onNodeWithTag(achievementRowTag(AchievementKey(psn, "base-0"))).performKeyInput {
                pressKey(Key.PageDown)
                pressKey(Key.PageDown)
            }
            waitRowFocused("002-0")
            onNodeWithTag(achievementRowTag(AchievementKey(psn, "002-0"))).performKeyInput {
                pressKey(Key.PageUp)
                pressKey(Key.PageUp)
            }
            waitRowFocused("base-0")
        }
    }

    @Test fun summaryOnlyHeaderShowsSummaryCounts() {
        withScreen(prepare = { repo ->
            repo.saveGameSummary(
                Game(psn, "Dark Souls", null, null, "PS4", null, null),
                null,
                Instant.fromEpochMilliseconds(5_000_000),
                Progress(4, 10),
            )
        }) {
            waitForText(NO_DETAIL_TEXT)
            waitForText("40%")
            waitForText("4/10")
        }
    }

    @Test fun narrowWidthUsesCompactBottomPanel() {
        withScreen(size = DpSize(640.dp, 360.dp)) {
            waitRowFocused("plat")
            val root = onNodeWithTag("game-detail-root").getUnclippedBoundsInRoot()
            val panel = onNodeWithTag(DETAIL_PANEL_TAG).assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue(panel.bottom <= root.bottom + 1.dp, "panel fuera del borde inferior: $panel / $root")
            assertTrue(panel.left <= root.left + 1.dp && panel.right >= root.right - 1.dp, "panel compacto debe ocupar el ancho: $panel / $root")
        }
    }

    @Test fun resyncDoesNotPullFocusOffTheSidebar() {
        withScreen(inShell = true) { repo ->
            waitRowFocused("plat")
            mainClock.advanceTimeBy(1_500)
            waitForIdle()
            onNodeWithTag(sidebarTag(Section.GAMES)).requestFocus()
            waitUntil(timeoutMillis = 10_000) {
                runCatching { onNodeWithTag(sidebarTag(Section.GAMES)).assertIsFocused() }.isSuccess
            }
            saveDetail(repo, listOf(unlock(plat, platAt), unlock(gold, goldAt), unlock(bronze, UNKNOWN_UNLOCK_TIME), unlock(silver, goldAt)))
            waitForText("Juego base 4/4")
            mainClock.advanceTimeBy(2_000)
            waitForIdle()
            onNodeWithTag(sidebarTag(Section.GAMES)).assertIsFocused()
        }
    }
}
