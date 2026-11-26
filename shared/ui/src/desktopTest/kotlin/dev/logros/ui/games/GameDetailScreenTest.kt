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
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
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
import dev.logros.data.db.LogrosDatabase
import dev.logros.data.repo.SqlAchievementRepository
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
import kotlinx.coroutines.cancel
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

    private fun newRepo(): SqlAchievementRepository {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        LogrosDatabase.Schema.create(driver)
        return SqlAchievementRepository(LogrosDatabase(driver))
    }

    private fun seeded(
        achievements: List<Achievement> = listOf(plat, gold, silver, bronze, dlc1, dlc2),
        unlocks: List<Unlock> = listOf(
            unlock(plat, platAt), unlock(gold, goldAt), unlock(bronze, UNKNOWN_UNLOCK_TIME), unlock(dlc1, dlcAt),
        ),
        withDetail: Boolean = true,
    ): SqlAchievementRepository = newRepo().also { repo ->
        runBlocking {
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
    }

    private fun saveDetail(
        repo: SqlAchievementRepository,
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
    private fun manyRows(groups: List<Pair<String, Int>>): SqlAchievementRepository = newRepo().also { repo ->
        var order = 0
        val achievements = groups.flatMap { (g, n) -> (0 until n).map { i -> ach("$g-$i", g, order++, Tier.BRONZE, 50.0) } }
        runBlocking {
            repo.saveGameDetail(
                Game(psn, "Dark Souls", null, null, "PS4", null, null),
                groups.mapIndexed { i, (g, _) -> AchievementGroup(psn, g, "DLC $g", i == 0) },
                achievements, emptyList(), Instant.fromEpochMilliseconds(5_000_000), null,
            )
        }
    }

    /** [size]: tamaño del área de contenido (Thor a densidad 2: 896×509 dp sin el armazón). */
    private fun withScreen(
        repo: SqlAchievementRepository,
        onBack: () -> Unit = {},
        size: DpSize? = null,
        inShell: Boolean = false,
        block: ComposeUiTest.() -> Unit,
    ) = runComposeUiTest {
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
            block()
        } finally {
            scope.cancel()
        }
    }

    private fun ComposeUiTest.waitForText(text: String) =
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun ComposeUiTest.waitForNoText(text: String) =
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText(text).fetchSemanticsNodes().isEmpty() }

    private fun ComposeUiTest.waitRowFocused(id: String) =
        waitUntil(timeoutMillis = 10_000) {
            runCatching { onNodeWithTag(achievementRowTag(AchievementKey(psn, id))).assertIsFocused() }.isSuccess
        }

    private fun ComposeUiTest.waitFocused(text: String) =
        waitUntil(timeoutMillis = 10_000) { runCatching { onNodeWithText(text).assertIsFocused() }.isSuccess }

    @Test fun showsEarnedDateAndRarity() {
        withScreen(seeded()) {
            waitForText("17/8/2026 · 12:38 p. m.")
            waitForText("4,1% · Ultra raro")
            waitForText("Juego base 3/4")
            waitForText("Artorias 1/2")
            waitForText("Fecha desconocida")
        }
    }

    @Test fun pageDownSwitchesToDlcTab() {
        withScreen(seeded()) {
            waitForText("name-gold")
            onNodeWithText("name-dlc2").assertDoesNotExist()
            // El foco inicial llega a la primera fila; recién entonces las teclas tienen destino.
            waitRowFocused("plat")
            onNodeWithTag(achievementRowTag(AchievementKey(psn, "plat"))).performKeyInput { pressKey(Key.PageDown) }
            waitForText("name-dlc2")
            waitForNoText("name-gold")
            waitRowFocused("dlc1")
        }
    }

    @Test fun clickingMaskedAchievementRevealsIt() {
        withScreen(seeded()) {
            waitForText("Logro oculto")
            waitForText("Pulsa A para revelarlo")
            onNodeWithText("Logro oculto").performClick()
            waitForText("name-silver")
        }
    }

    @Test fun hideEarnedEmptyTabKeepsFocus() {
        val all = listOf(plat, gold, silver, bronze).map { unlock(it, goldAt) }
        withScreen(seeded(unlocks = all)) {
            waitForText("Ocultar ganados")
            onNodeWithText("Ocultar ganados").performClick()
            waitForText("No quedan logros por ganar.")
            waitFocused("Ocultar ganados")
        }
    }

    @Test fun escapeCallsOnBack() {
        var backs = 0
        withScreen(seeded(), onBack = { backs++ }) {
            waitRowFocused("plat")
            onNodeWithTag(achievementRowTag(AchievementKey(psn, "plat"))).performKeyInput { pressKey(Key.Escape) }
            waitUntil(timeoutMillis = 10_000) { backs == 1 }
            assertEquals(1, backs)
        }
    }

    @Test fun gameWithoutDetailShowsMessage() {
        var backs = 0
        withScreen(seeded(withDetail = false), onBack = { backs++ }) {
            waitForText("Aún no hay logros sincronizados para este juego.")
            // Sin filas ni chips el foco cae en la raíz: Esc también vuelve.
            waitUntil(timeoutMillis = 10_000) { runCatching { onNodeWithTag("game-detail-root").assertIsFocused() }.isSuccess }
            onNodeWithTag("game-detail-root").performKeyInput { pressKey(Key.Escape) }
            waitUntil(timeoutMillis = 10_000) { backs == 1 }
        }
    }

    @Test fun detailArrivingWhileOpenKeepsFocusAndKeys() {
        var backs = 0
        val repo = seeded(withDetail = false)
        withScreen(repo, onBack = { backs++ }) {
            waitUntil(timeoutMillis = 10_000) { runCatching { onNodeWithTag("game-detail-root").assertIsFocused() }.isSuccess }
            saveDetail(repo)
            waitRowFocused("plat")
            onNodeWithTag(achievementRowTag(AchievementKey(psn, "plat"))).performKeyInput { pressKey(Key.PageDown) }
            waitForText("name-dlc2")
            waitRowFocused("dlc1")
            onNodeWithTag(achievementRowTag(AchievementKey(psn, "dlc1"))).performKeyInput { pressKey(Key.Escape) }
            waitUntil(timeoutMillis = 10_000) { backs == 1 }
        }
    }

    @Test fun focusedRowDisappearingMovesFocusToNeighbour() {
        val twoEarned = listOf(unlock(plat, platAt), unlock(gold, goldAt))
        val repo = seeded(unlocks = twoEarned)
        withScreen(repo) {
            waitForText("Ocultar ganados")
            onNodeWithText("Ocultar ganados").performClick()
            waitFocused("Ocultar ganados")
            // Ir y volver de la pestaña DLC deja el foco en la primera fila de la base (la bloqueada "silver").
            onNodeWithText("Ocultar ganados").performKeyInput { pressKey(Key.PageDown) }
            waitRowFocused("dlc1")
            onNodeWithTag(achievementRowTag(AchievementKey(psn, "dlc1"))).performKeyInput { pressKey(Key.PageUp) }
            waitRowFocused("silver")
            // La resincronización gana "silver": su fila desaparece y el foco pasa a la vecina.
            saveDetail(repo, twoEarned + unlock(silver, goldAt))
            waitRowFocused("bronze")
            // Ganar también "bronze" vacía la pestaña: el foco va al chip.
            saveDetail(repo, twoEarned + unlock(silver, goldAt) + unlock(bronze, goldAt))
            waitForText("No quedan logros por ganar.")
            waitFocused("Ocultar ganados")
        }
    }

    @Test fun sortChipCyclesOnClickAndKey() {
        withScreen(seeded()) {
            waitForText("Orden: Fecha ▾")
            onNodeWithText("Orden: Fecha ▾").performClick()
            waitForText("Orden: Rareza ▾")
            onNodeWithText("Orden: Rareza ▾").performKeyInput { pressKey(Key.F2) }
            waitForText("Orden: Tipo ▾")
        }
    }

    /** Prueba del revisor: base 30 + DLC 30, foco en la fila 25 de la base, AvPág → primera fila del DLC. */
    @Test fun switchingTabAfterScrollingDownFocusesFirstRowOfNewTab() {
        withScreen(manyRows(listOf("base" to 30, "001" to 30)), size = DpSize(896.dp, 509.dp)) {
            waitRowFocused("base-0")
            onNode(hasScrollToIndexAction()).performScrollToIndex(25)
            waitUntil(timeoutMillis = 10_000) {
                onAllNodesWithTag(achievementRowTag(AchievementKey(psn, "base-25"))).fetchSemanticsNodes().isNotEmpty()
            }
            onNodeWithTag(achievementRowTag(AchievementKey(psn, "base-25"))).requestFocus()
            waitRowFocused("base-25")
            onNodeWithTag(achievementRowTag(AchievementKey(psn, "base-25"))).performKeyInput { pressKey(Key.PageDown) }
            waitRowFocused("001-0")
        }
    }

    /** Dos AvPág seguidos (autorrepetición de R1) con 3 pestañas: se llega a la última y su primera fila tiene el foco. */
    @Test fun twoQuickNextTabPressesLandOnTheLastTab() {
        withScreen(manyRows(listOf("base" to 3, "001" to 3, "002" to 3))) {
            waitRowFocused("base-0")
            onNodeWithTag(achievementRowTag(AchievementKey(psn, "base-0"))).performKeyInput {
                pressKey(Key.PageDown)
                pressKey(Key.PageDown)
            }
            waitRowFocused("002-0")
            // Y de vuelta, también seguidos.
            onNodeWithTag(achievementRowTag(AchievementKey(psn, "002-0"))).performKeyInput {
                pressKey(Key.PageUp)
                pressKey(Key.PageUp)
            }
            waitRowFocused("base-0")
        }
    }

    /** Juego con solo resumen (4/10): el encabezado muestra esos contadores, como su fila en la lista. */
    @Test fun summaryOnlyHeaderShowsSummaryCounts() {
        val repo = newRepo()
        runBlocking {
            repo.saveGameSummary(Game(psn, "Dark Souls", null, null, "PS4", null, null), null, Instant.fromEpochMilliseconds(5_000_000), Progress(4, 10))
        }
        withScreen(repo) {
            waitForText(NO_DETAIL_TEXT)
            waitForText("10")
            waitForText("4")
            waitForText("40%")
        }
    }

    /** Columna izquierda de 330×485 dp (Thor a densidad 2): la gráfica entra entera, sin desplazarse. */
    @Test fun leftColumnFitsWithChartFullyVisible() {
        val all = listOf(unlock(plat, platAt), unlock(gold, goldAt), unlock(silver, goldAt), unlock(bronze, goldAt))
        withScreen(seeded(unlocks = all), size = DpSize(896.dp, 509.dp)) {
            waitForText("Avance en el tiempo")
            val column = onNodeWithTag("detail-left").getUnclippedBoundsInRoot()
            val chart = onNodeWithTag("detail-chart").getUnclippedBoundsInRoot()
            assertEquals(485f, (column.bottom - column.top).value, 1f)
            assertTrue(chart.top >= column.top, "gráfica arriba de la columna: $chart en $column")
            assertTrue(chart.bottom <= column.bottom + 0.5.dp, "gráfica fuera de la columna: $chart en $column")
            assertTrue(chart.bottom - chart.top >= 100.dp, "gráfica muy baja: $chart")
            onNodeWithTag("detail-chart").assertIsDisplayed()
        }
    }

    /** Con el foco en la barra lateral (Izquierda desde el detalle), una resincronización que cambia las filas no lo devuelve al detalle. */
    @Test fun resyncDoesNotPullFocusOffTheSidebar() {
        val repo = seeded()
        withScreen(repo, inShell = true) {
            waitRowFocused("plat")
            // Que termine la restauración lanzada al soltar el foco pendiente: aquí se prueba la de la resincronización.
            mainClock.advanceTimeBy(1_500)
            waitForIdle()
            onNodeWithTag(sidebarTag(Section.GAMES)).requestFocus()
            waitUntil(timeoutMillis = 10_000) { runCatching { onNodeWithTag(sidebarTag(Section.GAMES)).assertIsFocused() }.isSuccess }
            // "silver" pasa a ganado: cambian las filas y su orden.
            saveDetail(repo, listOf(unlock(plat, platAt), unlock(gold, goldAt), unlock(bronze, UNKNOWN_UNLOCK_TIME), unlock(silver, goldAt)))
            waitForText("name-silver")
            // Más que la ventana de la restauración del detalle (~1 s).
            mainClock.advanceTimeBy(2_000)
            waitForIdle()
            onNodeWithTag(sidebarTag(Section.GAMES)).assertIsFocused()
        }
    }
}
