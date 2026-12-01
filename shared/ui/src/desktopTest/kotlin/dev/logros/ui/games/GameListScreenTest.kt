package dev.logros.ui.games

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.logros.core.metrics.Progress
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.data.db.LogrosDatabase
import dev.logros.data.repo.SqlAchievementRepository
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
class GameListScreenTest {
    private fun newRepo(): SqlAchievementRepository {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        LogrosDatabase.Schema.create(driver)
        return SqlAchievementRepository(LogrosDatabase(driver))
    }

    private fun key(id: String) = GameKey(Platform.PSN, id)
    private fun game(k: GameKey, title: String) = Game(k, title, null, null, null, null, null)

    /** Siembra: "Alfa" (reciente, 5/10), "Beta" (10/10 completado), "Zeta" (antiguo, 1/10). */
    private fun seeded(): SqlAchievementRepository = newRepo().also { repo ->
        runBlocking {
            repo.saveGameSummary(game(key("1"), "Zeta"), null, Instant.fromEpochMilliseconds(1_000_000), Progress(1, 10))
            repo.saveGameSummary(game(key("2"), "Beta"), null, Instant.fromEpochMilliseconds(2_000_000), Progress(10, 10))
            repo.saveGameSummary(game(key("3"), "Alfa"), null, Instant.fromEpochMilliseconds(3_000_000), Progress(5, 10))
        }
    }

    private fun withScreen(
        repo: SqlAchievementRepository,
        focusKey: GameKey? = null,
        onOpen: (GameKey) -> Unit = {},
        block: ComposeUiTest.() -> Unit,
    ) = runComposeUiTest {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val vm = GameListViewModel(repo, null, scope)
            setContent {
                LogrosTheme { GameListScreen(vm, focusKey, onOpen) }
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

    @Test fun clickingARowOpensTheGame() {
        var opened: GameKey? = null
        withScreen(seeded(), onOpen = { opened = it }) {
            waitForText("Alfa")
            onNodeWithText("Beta").performClick()
            assertEquals(key("2"), opened)
        }
    }

    @Test fun sortKeyCyclesTheOrderChip() {
        withScreen(seeded()) {
            waitForText("Alfa")
            onNodeWithText("Orden: Reciente ▾").assertExists()
            onNodeWithTag("gameList").performKeyInput { pressKey(Key.F2) }
            waitForText("Orden: % completado ▾")
        }
    }

    @Test fun filterChipHidesCompletedGames() {
        withScreen(seeded()) {
            waitForText("Beta")
            onNodeWithText("En progreso").performClick()
            waitForNoText("Beta")
            onNodeWithText("Alfa").assertExists()
            onNodeWithText("Zeta").assertExists()
        }
    }

    @Test fun noMatchesShowsMessageAndKeepsFocusOnAChip() {
        withScreen(seeded()) {
            waitForText("Alfa")
            onNodeWithText("Xbox").performClick()
            waitForText("Ningún juego coincide con este filtro.")
            waitUntil(timeoutMillis = 10_000) { runCatching { onNodeWithText("Xbox").assertIsFocused() }.isSuccess }
        }
    }

    @Test fun focusReturnsToOpenedGame() {
        withScreen(seeded(), focusKey = key("1")) {
            waitForText("Zeta")
            waitUntil(timeoutMillis = 10_000) { runCatching { onNodeWithTag(gameRowTag(key("1"))).assertIsFocused() }.isSuccess }
        }
    }

    /** 80 juegos y un recuadro de 1024x400 dp: la fila del último juego nace fuera de pantalla. */
    @Test fun focusReturnsToFarAwayGame() = runComposeUiTest {
        val repo = newRepo()
        runBlocking {
            for (i in 1..80) {
                repo.saveGameSummary(game(key("$i"), "Juego $i"), null, Instant.fromEpochMilliseconds(1_000_000L * i), Progress(1, 10))
            }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val vm = GameListViewModel(repo, null, scope)
            // Orden reciente: el juego "1" es el último (índice 79).
            setContent {
                LogrosTheme { Box(Modifier.size(width = 1024.dp, height = 400.dp)) { GameListScreen(vm, key("1"), {}) } }
            }
            waitForText("Juego 1")
            waitUntil(timeoutMillis = 10_000) { runCatching { onNodeWithTag(gameRowTag(key("1"))).assertIsFocused() }.isSuccess }
            onNodeWithTag(gameRowTag(key("1"))).assertIsDisplayed()
            onNodeWithTag(gameRowTag(key("80"))).assertDoesNotExist()
            // Una emisión posterior no vuelve a robar el foco.
            runBlocking { repo.saveGameSummary(game(key("81"), "Juego 81"), null, Instant.fromEpochMilliseconds(99_000_000), Progress(1, 10)) }
            waitUntil(timeoutMillis = 10_000) { vm.rows.value.size == 81 }
            waitForIdle()
            onNodeWithTag(gameRowTag(key("1"))).assertIsFocused()
        } finally {
            scope.cancel()
        }
    }

    @Test fun firstRowFocusedWithoutFocusKey() {
        withScreen(seeded()) {
            waitForText("Alfa")
            waitUntil(timeoutMillis = 10_000) { runCatching { onNodeWithTag(gameRowTag(key("3"))).assertIsFocused() }.isSuccess }
        }
    }

    @Test fun emptyLibraryShowsHint() {
        withScreen(newRepo()) {
            onNodeWithText("Aún no hay juegos. Vincula una cuenta en Cuentas.").assertExists()
            waitUntil(timeoutMillis = 10_000) { runCatching { onNodeWithText("Todas").assertIsFocused() }.isSuccess }
        }
    }

    /**
     * Ancho de contenido de 576 dp (Thor a densidad alta): ningún chip se aplasta y el chip enfocado entra entero
     * a la vista (la fila de chips se desplaza).
     */
    @Test fun chipRowScrollsAtNarrowWidthAndShowsFocusedChip() = runComposeUiTest {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val vm = GameListViewModel(seeded(), null, scope)
            setContent {
                LogrosTheme { Box(Modifier.size(width = 576.dp, height = 400.dp)) { GameListScreen(vm, null, {}) } }
            }
            waitForText("Alfa")
            for (chip in listOf("Todas", "Steam", "RA", "Xbox", "Todos", "En progreso", "Completados", "Sin empezar", "Orden: Reciente ▾")) {
                val b = onNodeWithText(chip).getUnclippedBoundsInRoot()
                assertTrue(b.right - b.left >= 30.dp, "chip aplastado: $chip $b")
            }
            for (chip in listOf("Sin empezar", "Completados", "Orden: Reciente ▾", "Todas")) {
                onNodeWithText(chip).requestFocus()
                waitUntil(timeoutMillis = 10_000) { runCatching { onNodeWithText(chip).assertIsFocused() }.isSuccess }
                waitForIdle()
                val node = onNodeWithText(chip).fetchSemanticsNode()
                val unclipped = onNodeWithText(chip).getUnclippedBoundsInRoot()
                val visibleWidth = node.boundsInRoot.width / node.layoutInfo.density.density
                assertEquals((unclipped.right - unclipped.left).value, visibleWidth, 1f, "chip enfocado no entra entero: $chip")
                assertTrue(unclipped.left >= 0.dp && unclipped.right <= 576.dp, "chip enfocado fuera de la vista: $chip $unclipped")
            }
        } finally {
            scope.cancel()
        }
    }
}
