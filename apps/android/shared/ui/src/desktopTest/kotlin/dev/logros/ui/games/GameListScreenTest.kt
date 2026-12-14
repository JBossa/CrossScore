package dev.logros.ui.games

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.logros.core.metrics.Progress
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.rust.testing.openTestCore
import dev.logros.data.repo.AchievementRepository
import dev.logros.data.repo.GameListEntry
import dev.logros.ui.design.COMPLETION_SEAL_TAG
import dev.logros.ui.games.parts.LibraryGameCard
import dev.logros.ui.input.HintAction
import dev.logros.ui.theme.LogrosTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant

@OptIn(ExperimentalTestApi::class)
class GameListScreenTest {
    private fun key(id: String) = GameKey(Platform.PSN, id)
    private fun game(k: GameKey, title: String) = Game(k, title, null, null, null, null, null)

    /** Siembra: "Alfa" (reciente, 5/10), "Beta" (10/10 completado), "Zeta" (antiguo, 1/10); todos de PSN. */
    private suspend fun seedDefault(repo: AchievementRepository) {
        repo.saveGameSummary(game(key("1"), "Zeta"), null, Instant.fromEpochMilliseconds(1_000_000), Progress(1, 10))
        repo.saveGameSummary(game(key("2"), "Beta"), null, Instant.fromEpochMilliseconds(2_000_000), Progress(10, 10))
        repo.saveGameSummary(game(key("3"), "Alfa"), null, Instant.fromEpochMilliseconds(3_000_000), Progress(5, 10))
    }

    private fun withScreen(
        prepare: suspend (AchievementRepository) -> Unit = { seedDefault(it) },
        linked: List<Platform> = listOf(Platform.PSN),
        focusKey: GameKey? = null,
        onOpen: (GameKey) -> Unit = {},
        block: ComposeUiTest.() -> Unit,
    ) = openTestCore().use { core ->
        val repo = core.achievements
        runBlocking { prepare(repo) }
        runComposeUiTest {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val vm = GameListViewModel(repo, null, scope)
                setContent {
                    LogrosTheme { GameListScreen(vm, linked, focusKey, onOpen) }
                }
                block()
            } finally {
                runBlocking { scope.coroutineContext.job.cancelAndJoin() }
            }
        }
    }

    private fun ComposeUiTest.waitForText(text: String) =
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun ComposeUiTest.waitForNoText(text: String) =
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText(text).fetchSemanticsNodes().isEmpty() }

    private fun ComposeUiTest.waitFocused(tag: String) =
        waitUntil(timeoutMillis = 10_000) { runCatching { onNodeWithTag(tag).assertIsFocused() }.isSuccess }

    private fun ComposeUiTest.waitSelected(tag: String) = waitUntil(timeoutMillis = 10_000) {
        runCatching { onNodeWithTag(tag).assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true)) }
            .isSuccess
    }

    private fun ComposeUiTest.press(k: Key) = onNode(isFocused()).performKeyInput { pressKey(k) }

    private fun ComposeUiTest.cardCount(): Int =
        listOf("1", "2", "3", "4").sumOf { onAllNodesWithTag(gameRowTag(key(it))).fetchSemanticsNodes().size } +
            onAllNodesWithTag(gameRowTag(GameKey(Platform.STEAM, "9"))).fetchSemanticsNodes().size

    @Test fun searchesLibraryAndClearsOnBack() {
        withScreen {
            waitForText("Alfa")
            onNode(hasContentDescription("Buscar juegos")).performClick()
            val field = onNodeWithTag("games-search")
            field.performTextInput("BETA")
            waitForNoText("Alfa")
            assertEquals(1, cardCount())
            field.performKeyInput { pressKey(Key.Escape) }
            waitForText("Alfa")
            assertEquals(3, cardCount())
        }
    }

    @Test fun showsHeaderCountAndGrid() {
        withScreen {
            waitForText("Alfa")
            onNodeWithText("Juegos").assertIsDisplayed()
            waitUntil(timeoutMillis = 10_000) {
                runCatching { onNodeWithTag(GAMES_COUNT_TAG).assertTextEquals("3 juegos") }.isSuccess
            }
            assertEquals(3, cardCount())
            // Cuadrícula: con 1024 dp de ancho, las tres portadas van en la misma fila (orden reciente: Alfa, Beta, Zeta).
            // (La enfocada crece un poco: se comparan las otras dos y que la enfocada solape su fila.)
            val a = onNodeWithTag(gameRowTag(key("3"))).getUnclippedBoundsInRoot()
            val b = onNodeWithTag(gameRowTag(key("2"))).getUnclippedBoundsInRoot()
            val z = onNodeWithTag(gameRowTag(key("1"))).getUnclippedBoundsInRoot()
            assertEquals(b.top.value, z.top.value, 1f)
            assertTrue(a.top < b.bottom && b.top < a.bottom, "misma fila: $a $b")
            assertTrue(a.left < b.left && b.left < z.left, "orden en la fila: $a $b $z")
            // Portada vertical: más alta que ancha.
            assertTrue(a.bottom - a.top > a.right - a.left, "portada $a")
        }
    }

    @Test fun singleGameCountIsSingular() {
        withScreen(prepare = { repo ->
            repo.saveGameSummary(game(key("1"), "Solo"), null, Instant.fromEpochMilliseconds(1_000_000), Progress(1, 10))
        }) {
            waitForText("Solo")
            waitUntil(timeoutMillis = 10_000) {
                runCatching { onNodeWithTag(GAMES_COUNT_TAG).assertTextEquals("1 juego") }.isSuccess
            }
        }
    }

    @Test fun tarjetaMuestraSoloCompletadoYTiempoDeJuego() = runComposeUiTest {
        val juego = game(GameKey(Platform.XBOX, "reanimal"), "Reanimal").copy(playtimeMinutes = 2538)
        val primero = Instant.parse("2026-08-01T10:00:00Z")
        val últimaBase = Instant.parse("2026-08-11T10:00:00Z")
        val último = Instant.parse("2026-08-21T10:00:00Z")
        val entrada = GameListEntry(
            game = juego, hasDetail = true, base = Progress(4, 4), dlc = Progress(2, 2),
            dlcGroups = 1, earnedByTier = emptyMap(), points = Progress(100, 100),
            platinumAt = null, firstUnlockAt = primero, lastBaseUnlockAt = últimaBase,
            lastUnlockAt = último, raAward = null, lastActivityAt = último,
        )
        setContent { LogrosTheme { LibraryGameCard(toRowUi(entrada), {}, Modifier.size(240.dp, 480.dp)) {} } }

        onNodeWithText("Completado en 2 semanas, 6 días · 42,3 h jugadas")
            .assertIsDisplayed()
    }

    /** El juego completado lleva el sello en la portada; uno a medias, no. */
    @Test fun completedCardShowsSealOnlyWhenDone() = runComposeUiTest {
        fun entrada(base: Progress) = GameListEntry(
            game = game(GameKey(Platform.PSN, "x"), "X"), hasDetail = true, base = base, dlc = Progress(0, 0),
            dlcGroups = 0, earnedByTier = emptyMap(), points = null, platinumAt = null, firstUnlockAt = null,
            lastBaseUnlockAt = null, lastUnlockAt = null, raAward = null, lastActivityAt = null,
        )
        var row by mutableStateOf(toRowUi(entrada(Progress(63, 63))))
        setContent { LogrosTheme { LibraryGameCard(row, {}, Modifier.size(240.dp, 480.dp)) {} } }
        onNodeWithTag(COMPLETION_SEAL_TAG, useUnmergedTree = true).assertIsDisplayed()
        onNodeWithContentDescription("Completado", substring = true).assertIsDisplayed()
        row = toRowUi(entrada(Progress(10, 63)))
        onAllNodesWithTag(COMPLETION_SEAL_TAG, useUnmergedTree = true).assertCountEquals(0)
    }

    /** L1/R1 recorren las pastillas de plataforma (solo las vinculadas, sin dar la vuelta) y filtran la cuadrícula. */
    @Test fun l1r1ChangePlatformChip() {
        val steam = GameKey(Platform.STEAM, "9")
        withScreen(
            prepare = { repo ->
                seedDefault(repo)
                repo.saveGameSummary(game(steam, "Gamma"), null, Instant.fromEpochMilliseconds(500_000), Progress(2, 10))
            },
            linked = listOf(Platform.STEAM, Platform.PSN),
        ) {
            waitForText("Gamma")
            waitSelected(gamesChipTag(null))
            onNodeWithTag(gamesChipTag(Platform.XBOX)).assertDoesNotExist()
            onNodeWithTag(gamesChipTag(Platform.RETROACHIEVEMENTS)).assertDoesNotExist()
            // Orden de las pastillas: Todas, PS, Steam.
            val all = onNodeWithTag(gamesChipTag(null)).getUnclippedBoundsInRoot()
            val ps = onNodeWithTag(gamesChipTag(Platform.PSN)).getUnclippedBoundsInRoot()
            val st = onNodeWithTag(gamesChipTag(Platform.STEAM)).getUnclippedBoundsInRoot()
            assertTrue(all.left < ps.left && ps.left < st.left, "orden de pastillas: $all $ps $st")
            waitFocused(gameRowTag(key("3")))

            press(Key.PageDown)
            waitSelected(gamesChipTag(Platform.PSN))
            waitForNoText("Gamma")
            onNodeWithText("Alfa").assertExists()

            press(Key.ButtonR1)
            waitSelected(gamesChipTag(Platform.STEAM))
            waitForNoText("Alfa")
            onNodeWithText("Gamma").assertExists()

            // Sin dar la vuelta: R1 en la última no cambia nada.
            press(Key.PageDown)
            waitForIdle()
            onNodeWithTag(gamesChipTag(Platform.STEAM)).assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))

            press(Key.PageUp)
            waitSelected(gamesChipTag(Platform.PSN))
            // Gamma, la enfocada, ya no está: el foco va a la primera portada de PS.
            waitFocused(gameRowTag(key("3")))
            press(Key.ButtonL1)
            waitSelected(gamesChipTag(null))
            waitForText("Gamma")
        }
    }

    /** X cambia el orden; con el foco en la cuadrícula, el foco va a la primera portada del orden nuevo. */
    @Test fun xCyclesSort() {
        withScreen {
            waitForText("Alfa")
            onNodeWithText("Orden: Reciente").assertExists()
            waitFocused(gameRowTag(key("3")))
            press(Key.F2)
            waitForText("Orden: % completado")
            // % completado: Beta (100 %) primero, y el foco la sigue.
            waitFocused(gameRowTag(key("2")))
            press(Key.ButtonX)
            waitForText("Orden: Alfabético")
            waitFocused(gameRowTag(key("3")))
            press(Key.F2)
            waitForText("Orden: % global pendiente")
            waitFocused(gameRowTag(key("3")))
            onNodeWithTag(gameRowTag(key("2"))).assertDoesNotExist()
            press(Key.F2)
            waitForText("Orden: Reciente")
        }
    }

    /**
     * Un filtro sin resultados muestra el aviso y deja el foco en las pastillas: con L1/R1 desde una portada, en la de
     * la plataforma elegida; con un clic en un estado, en esa pastilla.
     */
    @Test fun emptyFilterKeepsFocusOnPills() {
        withScreen(linked = listOf(Platform.PSN, Platform.XBOX)) {
            waitForText("Alfa")
            waitFocused(gameRowTag(key("3")))
            press(Key.PageDown)
            waitSelected(gamesChipTag(Platform.PSN))
            press(Key.PageDown)
            waitSelected(gamesChipTag(Platform.XBOX))
            waitForText(NO_MATCH_TEXT)
            waitFocused(gamesChipTag(Platform.XBOX))
            onNodeWithTag(GAMES_COUNT_TAG).assertTextEquals("0 juegos")

            press(Key.PageUp)
            waitSelected(gamesChipTag(Platform.PSN))
            waitForText("Alfa")
            onNodeWithText("Sin empezar").performClick()
            waitForText(NO_MATCH_TEXT)
            waitUntil(timeoutMillis = 10_000) { runCatching { onNodeWithText("Sin empezar").assertIsFocused() }.isSuccess }
        }
    }

    /** El rango S–F va en una insignia sobre cada portada; sin logros, sin insignia. */
    @Test fun rankBadgeShown() {
        withScreen(prepare = { repo ->
            seedDefault(repo)
            repo.saveGameSummary(game(key("4"), "Vacío"), null, Instant.fromEpochMilliseconds(4_000_000), Progress(0, 0))
        }) {
            waitForText("Vacío")
            fun badge(k: GameKey, rank: String) =
                onAllNodes(hasContentDescription("Rango $rank") and hasAnyAncestor(hasTestTag(gameRowTag(k))), useUnmergedTree = true)
                    .fetchSemanticsNodes().size
            assertEquals(1, badge(key("2"), "S"))
            assertEquals(1, badge(key("3"), "C"))
            assertEquals(1, badge(key("1"), "E"))
            val vacio = onAllNodes(
                hasAnyAncestor(hasTestTag(gameRowTag(key("4")))) and
                    SemanticsMatcher("rango") { n ->
                        n.config.getOrElseNullable(SemanticsProperties.ContentDescription) { null }
                            ?.any { it.startsWith("Rango") } == true
                    },
                useUnmergedTree = true,
            ).fetchSemanticsNodes()
            assertTrue(vacio.isEmpty(), "un juego sin logros no lleva rango")
            // La insignia, arriba a la derecha de la portada.
            val card = onNodeWithTag(gameRowTag(key("2"))).getUnclippedBoundsInRoot()
            val s = onNode(hasContentDescription("Rango S") and hasAnyAncestor(hasTestTag(gameRowTag(key("2")))), useUnmergedTree = true)
                .getUnclippedBoundsInRoot()
            assertTrue(s.left > (card.left + card.right) / 2 && s.top < card.top + 40.dp, "insignia $s en $card")
        }
    }

    @Test fun focusRestoredByKey() {
        withScreen(focusKey = key("1")) {
            waitForText("Zeta")
            waitFocused(gameRowTag(key("1")))
        }
    }

    @Test fun clickingACardOpensTheGame() {
        var opened: GameKey? = null
        withScreen(onOpen = { opened = it }) {
            waitForText("Alfa")
            onNodeWithTag(gameRowTag(key("2"))).performClick()
            assertEquals(key("2"), opened)
        }
    }

    @Test fun filterChipHidesCompletedGames() {
        withScreen {
            waitForText("Beta")
            onNodeWithText("En progreso").performClick()
            waitForNoText("Beta")
            onNodeWithText("Alfa").assertExists()
            onNodeWithText("Zeta").assertExists()
            onNodeWithTag(GAMES_COUNT_TAG).assertTextEquals("2 juegos")
        }
    }

    /** 80 juegos y un recuadro de 1024x400 dp: la portada del último juego nace fuera de pantalla. */
    @Test fun focusReturnsToFarAwayGame() = openTestCore().use { core ->
        val repo = core.achievements
        runBlocking {
            for (i in 1..80) {
                repo.saveGameSummary(game(key("$i"), "Juego $i"), null, Instant.fromEpochMilliseconds(1_000_000L * i), Progress(1, 10))
            }
        }
        runComposeUiTest {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val vm = GameListViewModel(repo, null, scope)
                // Orden reciente: el juego "1" es el último (índice 79).
                setContent {
                    LogrosTheme {
                        Box(Modifier.size(width = 1024.dp, height = 400.dp)) { GameListScreen(vm, listOf(Platform.PSN), key("1"), {}) }
                    }
                }
                waitForText("Juego 1")
                waitFocused(gameRowTag(key("1")))
                onNodeWithTag(gameRowTag(key("1"))).assertIsDisplayed()
                onNodeWithTag(gameRowTag(key("80"))).assertDoesNotExist()
                // Una emisión posterior no vuelve a robar el foco.
                runBlocking { repo.saveGameSummary(game(key("81"), "Juego 81"), null, Instant.fromEpochMilliseconds(99_000_000), Progress(1, 10)) }
                waitUntil(timeoutMillis = 10_000) { vm.rows.value.size == 81 }
                waitForIdle()
                onNodeWithTag(gameRowTag(key("1"))).assertIsFocused()
            } finally {
                runBlocking { scope.coroutineContext.job.cancelAndJoin() }
            }
        }
    }

    @Test fun firstCardFocusedWithoutFocusKey() {
        withScreen {
            waitForText("Alfa")
            waitFocused(gameRowTag(key("3")))
        }
    }

    @Test fun emptyLibraryShowsHint() {
        withScreen(prepare = {}) {
            waitForText("Aún no hay juegos. Vincula una cuenta en Ajustes.")
            assertEquals("Aún no hay juegos. Vincula una cuenta en Ajustes.", EMPTY_LIBRARY_TEXT)
            waitFocused(gamesChipTag(null))
        }
    }

    /** Si se desvincula la plataforma elegida, el filtro vuelve a Todas. */
    @Test fun unlinkedPlatformFallsBackToAll() = openTestCore().use { core ->
        runBlocking { seedDefault(core.achievements) }
        runComposeUiTest {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val vm = GameListViewModel(core.achievements, null, scope)
                var linked by mutableStateOf(listOf(Platform.PSN, Platform.XBOX))
                setContent { LogrosTheme { GameListScreen(vm, linked, null, {}) } }
                waitForText("Alfa")
                onNodeWithTag(gamesChipTag(Platform.XBOX)).performClick()
                waitForText(NO_MATCH_TEXT)
                linked = listOf(Platform.PSN)
                waitSelected(gamesChipTag(null))
                waitForText("Alfa")
                assertEquals(null, vm.query.value.platform)
            } finally {
                runBlocking { scope.coroutineContext.job.cancelAndJoin() }
            }
        }
    }

    /**
     * Pantalla baja (contenido de 532x306 dp, 640x360 con el riel): la portada enfocada cabe entera con su halo, sin
     * salirse del recuadro.
     */
    @Test fun focusedCardFitsOnShortScreen() = openTestCore().use { core ->
        runBlocking { seedDefault(core.achievements) }
        runComposeUiTest {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val vm = GameListViewModel(core.achievements, null, scope)
                setContent {
                    LogrosTheme { Box(Modifier.size(width = 532.dp, height = 306.dp)) { GameListScreen(vm, listOf(Platform.PSN), key("1"), {}) } }
                }
                waitForText("Zeta")
                waitFocused(gameRowTag(key("1")))
                waitForIdle()
                val b = onNodeWithTag(gameRowTag(key("1"))).getUnclippedBoundsInRoot()
                assertTrue(b.top >= 8.dp && b.bottom <= 306.dp - 8.dp, "portada fuera de la vista: $b")
                assertTrue(b.left >= 8.dp && b.right <= 532.dp - 8.dp, "portada fuera de la vista: $b")
            } finally {
                runBlocking { scope.coroutineContext.job.cancelAndJoin() }
            }
        }
    }

    /**
     * Ancho de contenido de 576 dp (Thor a densidad alta): ninguna pastilla se aplasta y la enfocada entra entera a la
     * vista (la fila de pastillas se desplaza).
     */
    @Test fun chipRowScrollsAtNarrowWidthAndShowsFocusedChip() = openTestCore().use { core ->
        runBlocking { seedDefault(core.achievements) }
        runComposeUiTest {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val vm = GameListViewModel(core.achievements, null, scope)
                setContent {
                    LogrosTheme {
                        Box(Modifier.size(width = 576.dp, height = 400.dp)) {
                            GameListScreen(vm, Platform.entries.toList(), null, {})
                        }
                    }
                }
                waitForText("Alfa")
                for (chip in listOf("Todas", "PS", "Steam", "RA", "Xbox", "Todos", "En progreso", "Completados", "Sin empezar", "Orden: Reciente")) {
                    val b = onNodeWithText(chip).getUnclippedBoundsInRoot()
                    assertTrue(b.right - b.left >= 30.dp, "pastilla aplastada: $chip $b")
                }
                for (chip in listOf("Sin empezar", "Completados", "Orden: Reciente", "Todas")) {
                    onNodeWithText(chip).requestFocus()
                    waitUntil(timeoutMillis = 10_000) { runCatching { onNodeWithText(chip).assertIsFocused() }.isSuccess }
                    waitForIdle()
                    val node = onNodeWithText(chip).fetchSemanticsNode()
                    val unclipped = onNodeWithText(chip).getUnclippedBoundsInRoot()
                    val visibleWidth = node.boundsInRoot.width / node.layoutInfo.density.density
                    assertEquals((unclipped.right - unclipped.left).value, visibleWidth, 1f, "pastilla enfocada no entra entera: $chip")
                    assertTrue(unclipped.left >= 0.dp && unclipped.right <= 576.dp, "pastilla enfocada fuera de la vista: $chip $unclipped")
                }
            } finally {
                runBlocking { scope.coroutineContext.job.cancelAndJoin() }
            }
        }
    }

    private fun ComposeUiTest.focusedTag(): String? =
        onAllNodes(isFocused()).fetchSemanticsNodes().firstOrNull()?.config?.getOrElseNullable(SemanticsProperties.TestTag) { null }

    /** El D-pad sube de la cuadrícula a las pastillas y baja de ellas a la cuadrícula. */
    @Test fun dpadGoesFromGridToPillsAndBack() = openTestCore().use { core ->
        runBlocking { seedDefault(core.achievements) }
        runComposeUiTest {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val vm = GameListViewModel(core.achievements, null, scope)
                lateinit var fm: FocusManager
                setContent {
                    fm = LocalFocusManager.current
                    LogrosTheme { Box(Modifier.size(width = 960.dp, height = 480.dp)) { GameListScreen(vm, listOf(Platform.PSN), null, {}) } }
                }
                waitForText("Alfa")
                waitFocused(gameRowTag(key("3")))
                runOnIdle { fm.moveFocus(FocusDirection.Up) }
                waitUntil(timeoutMillis = 10_000) { onAllNodes(isFocused() and hasAnyAncestor(hasTestTag(gameRowTag(key("3"))))).fetchSemanticsNodes().isEmpty() && onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty() }
                val chip = onNode(isFocused()).fetchSemanticsNode()
                assertTrue(chip.config.getOrElseNullable(SemanticsProperties.TestTag) { null }?.startsWith("game-row") != true, "sigue en una portada")
                assertTrue(chip.boundsInRoot.bottom < onNodeWithTag(gameRowTag(key("3"))).fetchSemanticsNode().boundsInRoot.top, "no subió a las pastillas")
                runOnIdle { fm.moveFocus(FocusDirection.Down) }
                waitUntil(timeoutMillis = 10_000) { focusedTag()?.startsWith("game-row") == true }
            } finally {
                runBlocking { scope.coroutineContext.job.cancelAndJoin() }
            }
        }
    }

    /** Bajando con el D-pad por 40 portadas, la enfocada se ve entera con su halo. */
    @Test fun dpadDownKeepsFocusedCardInView() = openTestCore().use { core ->
        val repo = core.achievements
        runBlocking {
            for (i in 1..40) {
                repo.saveGameSummary(game(key("$i"), "Juego $i"), null, Instant.fromEpochMilliseconds(1_000_000L * i), Progress(1, 10))
            }
        }
        runComposeUiTest {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val vm = GameListViewModel(repo, null, scope)
                lateinit var fm: FocusManager
                setContent {
                    fm = LocalFocusManager.current
                    LogrosTheme { Box(Modifier.size(width = 960.dp, height = 480.dp)) { GameListScreen(vm, listOf(Platform.PSN), null, {}) } }
                }
                waitForText("Juego 40")
                waitFocused(gameRowTag(key("40")))
                repeat(4) { step ->
                    val before = focusedTag()
                    runOnIdle { fm.moveFocus(FocusDirection.Down) }
                    waitUntil(timeoutMillis = 10_000) { focusedTag() != before }
                    waitForIdle()
                    val b = onNode(isFocused()).getUnclippedBoundsInRoot()
                    assertTrue(b.top >= 8.dp && b.bottom <= 480.dp - 8.dp, "paso $step: portada enfocada fuera de la vista $b")
                }
            } finally {
                runBlocking { scope.coroutineContext.job.cancelAndJoin() }
            }
        }
    }

    @Test fun platformHintOnlyWithSomethingToSwitch() {
        assertFalse(gameListHints(1).any { it.action == HintAction.TABS })
        assertTrue(gameListHints(3).any { it.action == HintAction.TABS && it.text == "Plataforma" })
    }
}
