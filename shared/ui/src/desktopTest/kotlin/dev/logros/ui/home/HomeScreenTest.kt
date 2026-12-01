package dev.logros.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.logros.core.metrics.Progress
import dev.logros.core.model.Account
import dev.logros.core.model.Achievement
import dev.logros.core.model.AchievementGroup
import dev.logros.core.model.AchievementKey
import dev.logros.core.model.BASE_GROUP_ID
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.Tier
import dev.logros.core.model.Unlock
import dev.logros.data.db.LogrosDatabase
import dev.logros.data.repo.SqlAchievementRepository
import dev.logros.data.repo.SyncError
import dev.logros.data.repo.SyncErrorKind
import dev.logros.ui.design.GlowHaloWidth
import dev.logros.ui.home.parts.HOME_HERO_VIDEO_TAG
import dev.logros.ui.input.Hint
import dev.logros.ui.input.HintAction
import dev.logros.ui.theme.LogrosTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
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

    // Destacados por actividad: Alfa, Beta, Gamma. Próximo objetivo: Beta (le faltan 2).
    private val alfa = GameKey(Platform.PSN, "1")
    private val beta = GameKey(Platform.STEAM, "2")
    private val gamma = GameKey(Platform.PSN, "3")

    private fun seeded(withAlert: Boolean = false) = newRepo().also { repo ->
        runBlocking {
            repo.upsertAccount(account(Platform.PSN))
            repo.upsertAccount(account(Platform.STEAM))
            repo.saveGameSummary(Game(alfa, "Alfa", null, null, null, null, null), null, t0, Progress(5, 10))
            repo.saveGameSummary(Game(beta, "Beta", null, null, null, null, null), null, t0 - 1.hours, Progress(8, 10))
            repo.saveGameSummary(Game(gamma, "Gamma", null, null, null, null, null), null, t0 - 2.hours, Progress(1, 10))
            if (withAlert) repo.setSyncError(Platform.PSN, SyncError(SyncErrorKind.UNAUTHORIZED, "Sesión caducada", t0))
        }
    }

    /** Un desbloqueo con fecha en [game] (sale en «Actividad reciente»). */
    private fun SqlAchievementRepository.unlock(game: GameKey, title: String, name: String, at: Instant) = runBlocking {
        val key = AchievementKey(game, name)
        saveGameDetail(
            Game(game, title, null, null, null, null, null),
            listOf(AchievementGroup(game, BASE_GROUP_ID, "Base", true)),
            listOf(Achievement(key, BASE_GROUP_ID, name, "d", null, Tier.GOLD, 10, null, false, 0)),
            listOf(Unlock(key, at, null)),
            at, at,
        )
    }

    private fun withScreen(
        repo: SqlAchievementRepository,
        onOpenProfile: (Platform) -> Unit = {},
        onOpenGame: (GameKey) -> Unit = {},
        onRelink: (Platform) -> Unit = {},
        onAddProfile: () -> Unit = {},
        block: ComposeUiTest.() -> Unit,
    ) = runComposeUiTest {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val vm = HomeViewModel(repo, null, scope)
            setContent { LogrosTheme { HomeScreen(vm, null, onOpenProfile, onOpenGame, onRelink, onAddProfile) } }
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

    /** El destacado muestra [title] (sin logo, el título va en texto). */
    private fun ComposeUiTest.waitFeatured(title: String) = waitUntil(timeoutMillis = 10_000) {
        onAllNodes(hasText(title) and hasAnyAncestor(hasTestTag(HOME_FEATURED_TAG))).fetchSemanticsNodes().isNotEmpty()
    }

    private fun ComposeUiTest.press(key: Key) = onNode(isFocused()).performKeyInput { pressKey(key) }

    /** Enfoca [tag] (trayéndolo a la vista) y pulsa A (Intro). */
    private fun ComposeUiTest.focusAndConfirm(tag: String) {
        waitForTag(tag)
        onNodeWithTag(tag).performScrollTo().requestFocus()
        waitFocused(tag)
        press(Key.Enter)
        waitForIdle()
    }

    /** El Inicio solo, en una caja de [width]×[height] (lo que le deja el armazón a esa ventana). */
    private fun withSizedScreen(
        repo: SqlAchievementRepository,
        width: Dp,
        height: Dp,
        block: ComposeUiTest.(FocusManager) -> Unit,
    ) = runComposeUiTest {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val vm = HomeViewModel(repo, null, scope)
            lateinit var focus: FocusManager
            setContent {
                LogrosTheme {
                    focus = LocalFocusManager.current
                    Box(Modifier.size(width, height)) { HomeScreen(vm, null, {}, {}, {}, {}) }
                }
            }
            block(focus)
        } finally {
            scope.cancel()
        }
    }

    /** Cuatro cuentas con usuarios largos, seis juegos recientes y un desbloqueo (las dos columnas de abajo). */
    private fun crowded() = seeded().also { repo ->
        runBlocking {
            repo.upsertAccount(Account(Platform.PSN, "id-PSN", "JBossa100PSN", null, emptyMap()))
            repo.upsertAccount(Account(Platform.STEAM, "id-STEAM", "JBøssSteam", null, emptyMap()))
            repo.upsertAccount(Account(Platform.RETROACHIEVEMENTS, "id-RA", "JBossRetro", null, emptyMap()))
            repo.upsertAccount(Account(Platform.XBOX, "id-XBOX", "JBoss5144XB", null, emptyMap()))
            (4..6).forEach {
                val k = GameKey(Platform.XBOX, "$it")
                repo.saveGameSummary(Game(k, "Juego $it", null, null, null, null, null), null, t0 - it.hours, Progress(1, 10))
            }
        }
        repo.unlock(gamma, "Gamma", "Primer paso", t0 - 1.hours)
    }

    /**
     * 640×360 (el Inicio en 532×306): el destacado y la tarjeta de progreso no caben juntos, así que la tarjeta es una
     * parada del D-pad justo después de «Ver logros», y al llegar a ella se ve entera, con la gráfica.
     */
    @Test fun progressCardIsAStopWhenItDoesNotFitWithTheHero() = withSizedScreen(seeded(), 532.dp, 306.dp) { focus ->
        waitFocused(HOME_FEATURED_OPEN_TAG)
        runOnIdle { focus.moveFocus(FocusDirection.Down) }
        waitFocused(HOME_PROGRESS_TAG)
        val root = onNodeWithTag(HOME_ROOT_TAG).getUnclippedBoundsInRoot()
        waitUntil(timeoutMillis = 5_000) {
            val card = onNodeWithTag(HOME_PROGRESS_TAG).getUnclippedBoundsInRoot()
            card.top >= root.top && card.bottom <= root.bottom
        }
        repeat(12) { onNodeWithTag("activity-bar-$it", useUnmergedTree = true).assertIsDisplayed() }
        // A no hace nada en ella; abajo, las portadas.
        press(Key.Enter)
        waitFocused(HOME_PROGRESS_TAG)
        // Abajo, una portada (la más cercana al centro de la tarjeta, que ocupa todo el ancho).
        runOnIdle { focus.moveFocus(FocusDirection.Down) }
        val covers = listOf(alfa, beta, gamma).map { hasTestTag(homeRecentTag(it)) }.reduce { a, b -> a or b }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(covers and isFocused()).fetchSemanticsNodes().isNotEmpty() }
    }

    /** A 960×540 (el Inicio en 852×486) las cuatro tarjetas de plataforma enseñan el usuario entero. */
    @Test fun platformUsernamesAreWholeOnTheThor() = withSizedScreen(crowded(), 852.dp, 486.dp) { _ ->
        val names = mapOf(
            Platform.PSN to "JBossa100PSN", Platform.STEAM to "JBøssSteam",
            Platform.RETROACHIEVEMENTS to "JBossRetro", Platform.XBOX to "JBoss5144XB",
        )
        waitForTag(homeProfileTag(Platform.XBOX))
        for ((p, name) in names) {
            val matcher = hasText(name) and hasAnyAncestor(hasTestTag(homeProfileTag(p)))
            waitUntil(timeoutMillis = 10_000) {
                onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
            val node = onNode(matcher, useUnmergedTree = true).fetchSemanticsNode()
            val layouts = mutableListOf<TextLayoutResult>()
            node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
            assertTrue(layouts.isNotEmpty(), "sin texto medido para $name")
            // Recortado = puntos suspensivos en su única línea. (hasVisualOverflow no sirve aquí: con Ellipsis el párrafo
            // se mide a todo el ancho disponible y el texto ocupa menos, así que siempre «desborda» en ancho.)
            val text = layouts.single()
            assertTrue(!text.multiParagraph.didExceedMaxLines && !text.isLineEllipsized(0), "el usuario $name se recorta")
        }
    }

    /**
     * A dos columnas (1280×720, el Inicio en 1016×666), el D-pad llega a la columna derecha: desde una portada de la
     * derecha, abajo va a una tarjeta de plataforma y luego al próximo objetivo; desde una fila de actividad, a la
     * derecha va a esa columna.
     */
    @Test fun dpadReachesTheRightColumn() = withSizedScreen(crowded(), 1016.dp, 666.dp) { focus ->
        waitFocused(HOME_FEATURED_OPEN_TAG)
        val cards = Platform.entries.map { hasTestTag(homeProfileTag(it)) }.reduce { a, b -> a or b }
        fun cardFocused() = onAllNodes(cards and isFocused()).fetchSemanticsNodes().isNotEmpty()
        // La quinta portada queda encima de la columna derecha.
        val fifth = GameKey(Platform.XBOX, "5")
        waitForTag(homeRecentTag(fifth))
        val cover = onNodeWithTag(homeRecentTag(fifth)).getUnclippedBoundsInRoot()
        val column = onNodeWithTag(homeProfileTag(Platform.PSN)).getUnclippedBoundsInRoot()
        assertTrue(cover.left >= column.left, "la portada $cover no queda sobre la columna derecha $column")
        onNodeWithTag(homeRecentTag(fifth)).requestFocus()
        waitFocused(homeRecentTag(fifth))
        runOnIdle { focus.moveFocus(FocusDirection.Down) }
        waitUntil(timeoutMillis = 5_000) { cardFocused() }
        runOnIdle { focus.moveFocus(FocusDirection.Down) }
        // Con cuatro cuentas el resumen puede ir en dos filas: la segunda está también en la columna.
        if (cardFocused()) runOnIdle { focus.moveFocus(FocusDirection.Down) }
        waitFocused(HOME_NEXT_GOAL_TAG)

        onNodeWithTag(homeActivityTag(0)).performScrollTo().requestFocus()
        waitFocused(homeActivityTag(0))
        runOnIdle { focus.moveFocus(FocusDirection.Right) }
        waitUntil(timeoutMillis = 5_000) {
            cardFocused() || runCatching { onNodeWithTag(HOME_NEXT_GOAL_TAG).assertIsFocused() }.isSuccess
        }
    }

    /**
     * Lo enfocado solo lleva el halo del acento, sin el velo gris de Material encima: un punto de la fila de actividad
     * lejos del halo y del contenido es igual con y sin foco.
     */
    @Test fun focusedRowHasNoGreyStateLayer() {
        val repo = seeded()
        repo.unlock(gamma, "Gamma", "Primer paso", t0 - 1.hours)
        withSizedScreen(repo, 1016.dp, 666.dp) { focus ->
            waitFocused(HOME_FEATURED_OPEN_TAG)
            onNodeWithTag(homeActivityTag(0)).performScrollTo().requestFocus()
            waitFocused(homeActivityTag(0))
            waitForIdle()
            val focused = snapshot(homeActivityTag(0))
            runOnIdle { focus.clearFocus() }
            waitForIdle()
            val unfocused = snapshot(homeActivityTag(0))
            // Entre la línea de tiempo (x = 14 dp) y el icono (x = 30 dp), por encima del punto: a 24 × 12 dp.
            val x = (24 * density.density).toInt()
            val y = (12 * density.density).toInt()
            assertEquals(unfocused[x, y], focused[x, y], "la fila enfocada lleva un velo encima")
        }
    }

    @Test fun hintsAreOpenFeaturedAndSync() {
        assertEquals(
            listOf(Hint(HintAction.CONFIRM, "Abrir"), Hint(HintAction.TABS, "Destacado"), Hint(HintAction.SYNC, "Sincronizar")),
            HOME_HINTS,
        )
    }

    @Test fun featuredHintShowsOnlyWithMoreThanOneFeatured() {
        assertEquals(HOME_HINTS, homeHints(2))
        val single = homeHints(1)
        assertEquals(listOf(HintAction.CONFIRM, HintAction.SYNC), single.map { it.action })
        assertEquals(single, homeHints(0))
    }

    /** Primera sincronización: con cuentas sin juegos el foco empieza en una tarjeta; al llegar el destacado, pasa a «Ver logros». */
    @Test fun firstSyncMovesFocusToFeaturedOpenOnce() {
        val repo = newRepo()
        runBlocking { repo.upsertAccount(account(Platform.PSN)) }
        withScreen(repo) {
            waitFocused(homeProfileTag(Platform.PSN))
            runBlocking {
                repo.saveGameSummary(Game(alfa, "Alfa", null, null, null, null, null), null, t0, Progress(5, 10))
            }
            waitFocused(HOME_FEATURED_OPEN_TAG)
        }
    }

    /** Si el usuario ya movió el foco antes de llegar el primer destacado, no se le quita. */
    @Test fun firstSyncDoesNotStealFocusWhenTheUserMovedIt() {
        val repo = newRepo()
        runBlocking {
            repo.upsertAccount(account(Platform.PSN))
            repo.upsertAccount(account(Platform.STEAM))
        }
        withScreen(repo) {
            waitFocused(homeProfileTag(Platform.PSN))
            onNodeWithTag(homeProfileTag(Platform.STEAM)).requestFocus()
            waitFocused(homeProfileTag(Platform.STEAM))
            runBlocking {
                repo.saveGameSummary(Game(alfa, "Alfa", null, null, null, null, null), null, t0, Progress(5, 10))
            }
            waitFeatured("Alfa")
            waitForIdle()
            onNodeWithTag(homeProfileTag(Platform.STEAM)).assertIsFocused()
        }
    }

    /** El video del destacado no se mantiene mientras el destacado está fuera de la pantalla. */
    @Test fun heroVideoStopsWhenScrolledOffScreen() {
        val repo = newRepo()
        runBlocking {
            repo.upsertAccount(account(Platform.PSN))
            repo.upsertAccount(
                Account(Platform.STEAM, "id-STEAM", "user-STEAM", null, mapOf("backgroundMp4" to "https://cdn/v.mp4")),
            )
            repo.saveGameSummary(Game(alfa, "Alfa", null, null, null, null, null), null, t0, Progress(5, 10))
        }
        withScreen(repo) {
            waitForTag(HOME_HERO_VIDEO_TAG)
            repeat(3) {
                onNodeWithTag(HOME_ROOT_TAG).performTouchInput { swipeUp() }
                waitForIdle()
            }
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(HOME_HERO_VIDEO_TAG).fetchSemanticsNodes().isEmpty() }
            onNodeWithTag(HOME_FEATURED_OPEN_TAG).performScrollTo()
            waitForTag(HOME_HERO_VIDEO_TAG)
        }
    }

    @Test fun initialFocusIsFeaturedOpen() {
        withScreen(seeded()) {
            waitFocused(HOME_FEATURED_OPEN_TAG)
            onNodeWithText("Ver logros").assertIsDisplayed()
            waitFeatured("Alfa")
        }
    }

    @Test fun showsEverySection() {
        val repo = seeded()
        repo.unlock(beta, "Beta", "Primer paso", t0 - 1.hours)
        withScreen(repo) {
            waitForText("Actividad reciente")
            for (t in listOf(
                "Hola, user-PSN", "Sigue jugando", "Completado medio", "Platinos / 100%", "Completados",
                "Logros totales", "Actividad (12 semanas)", "Jugado recientemente", "Resumen por plataforma",
                "Próximo objetivo", "Primer paso",
            )) {
                onNodeWithText(t).assertExists()
            }
            onNodeWithTag(homeRecentTag(alfa)).assertExists()
            onNodeWithTag(homeProfileTag(Platform.PSN)).assertExists()
            onNodeWithTag(homeProfileTag(Platform.STEAM)).assertExists()
            onNodeWithTag(HOME_NEXT_GOAL_TAG).assertExists()
        }
    }

    @Test fun l1r1CycleFeaturedWithoutWrapping() {
        withScreen(seeded()) {
            waitFocused(HOME_FEATURED_OPEN_TAG)
            waitFeatured("Alfa")
            // R1 (AvPág), tres veces: se queda en el tercero, no vuelve al primero.
            repeat(3) {
                press(Key.PageDown)
                waitForIdle()
            }
            waitFeatured("Gamma")
            // L1 (RePág): el segundo.
            press(Key.PageUp)
            waitFeatured("Beta")
            // El foco no se mueve del botón.
            onNodeWithTag(HOME_FEATURED_OPEN_TAG).assertIsFocused()
        }
    }

    @Test fun openFeaturedOpensGame() {
        var opened: GameKey? = null
        withScreen(seeded(), onOpenGame = { opened = it }) {
            waitFocused(HOME_FEATURED_OPEN_TAG)
            press(Key.PageDown)
            waitFeatured("Beta")
            press(Key.Enter)
            waitForIdle()
            assertEquals(beta, opened)
        }
    }

    @Test fun recentCoverOpensGame() {
        var opened: GameKey? = null
        withScreen(seeded(), onOpenGame = { opened = it }) {
            waitFocused(HOME_FEATURED_OPEN_TAG)
            focusAndConfirm(homeRecentTag(gamma))
            assertEquals(gamma, opened)
        }
    }

    @Test fun platformCardOpensProfile() {
        var opened: Platform? = null
        withScreen(seeded(), onOpenProfile = { opened = it }) {
            waitFocused(HOME_FEATURED_OPEN_TAG)
            focusAndConfirm(homeProfileTag(Platform.STEAM))
            assertEquals(Platform.STEAM, opened)
        }
    }

    @Test fun activityRowOpensGame() {
        val repo = seeded()
        repo.unlock(gamma, "Gamma", "Primer paso", t0 - 1.hours)
        var opened: GameKey? = null
        withScreen(repo, onOpenGame = { opened = it }) {
            waitFocused(HOME_FEATURED_OPEN_TAG)
            focusAndConfirm(homeActivityTag(0))
            assertEquals(gamma, opened)
        }
    }

    @Test fun nextGoalOpensGame() {
        var opened: GameKey? = null
        withScreen(seeded(), onOpenGame = { opened = it }) {
            waitForText("Te faltan 2 logros para completar Beta")
            focusAndConfirm(HOME_NEXT_GOAL_TAG)
            assertEquals(beta, opened)
        }
    }

    @Test fun noAccountsShowsOnlyLinkCard() {
        var added = 0
        withScreen(newRepo(), onAddProfile = { added++ }) {
            waitForText("Vincula una cuenta para empezar")
            onNodeWithText("Agregar perfil").assertIsDisplayed()
            for (t in listOf(
                "Completado medio", "Jugado recientemente", "Actividad reciente", "Resumen por plataforma",
                "Próximo objetivo", "Sin objetivos pendientes", "Ver logros",
            )) {
                assertTrue(onAllNodesWithText(t).fetchSemanticsNodes().isEmpty(), "sobra «$t» sin cuentas")
            }
            onNodeWithTag(HOME_FEATURED_TAG).assertDoesNotExist()
            waitFocused(HOME_ADD_PROFILE_TAG)
            press(Key.Enter)
            waitForIdle()
            assertEquals(1, added)
        }
    }

    @Test fun alertsComeFirstAndRelink() {
        var relinked: Platform? = null
        withScreen(seeded(withAlert = true), onRelink = { relinked = it }) {
            waitForText("Volver a vincular")
            onNodeWithTag(homeAlertTag(Platform.PSN)).assertExists()
            waitUntil(timeoutMillis = 10_000) {
                runCatching { onNodeWithText("Volver a vincular").assertIsFocused() }.isSuccess
            }
            // El aviso va encima del destacado.
            val alert = onNodeWithTag(homeAlertTag(Platform.PSN)).getUnclippedBoundsInRoot()
            val hero = onNodeWithTag(HOME_FEATURED_TAG).getUnclippedBoundsInRoot()
            assertTrue(alert.bottom <= hero.top, "aviso $alert, destacado $hero")
            press(Key.Enter)
            waitForIdle()
            assertEquals(Platform.PSN, relinked)
        }
    }

    @Test fun focusMovesToFeaturedWhenFocusedAlertDisappears() {
        val repo = seeded(withAlert = true)
        withScreen(repo) {
            waitUntil(timeoutMillis = 10_000) {
                runCatching { onNodeWithText("Volver a vincular").assertIsFocused() }.isSuccess
            }
            runBlocking { repo.clearSyncError(Platform.PSN) }
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Volver a vincular").fetchSemanticsNodes().isEmpty() }
            waitFocused(HOME_FEATURED_OPEN_TAG)
        }
    }

    @Test fun laterEmissionsDoNotStealFocus() {
        val repo = seeded()
        withScreen(repo) {
            waitFocused(HOME_FEATURED_OPEN_TAG)
            onNodeWithTag(homeProfileTag(Platform.STEAM)).performScrollTo().requestFocus()
            waitFocused(homeProfileTag(Platform.STEAM))
            runBlocking { repo.setSyncError(Platform.PSN, SyncError(SyncErrorKind.NETWORK, null, t0)) }
            waitForText("Volver a vincular")
            repeat(10) { mainClock.advanceTimeBy(100); waitForIdle() }
            waitFocused(homeProfileTag(Platform.STEAM))
        }
    }

    private fun ComposeUiTest.snapshot(tag: String) = onNodeWithTag(tag).captureToImage().toPixelMap()

    private fun changedPixels(a: PixelMap, b: PixelMap): Int {
        var changed = 0
        for (x in 0 until minOf(a.width, b.width)) for (y in 0 until minOf(a.height, b.height)) {
            if (a[x, y] != b[x, y]) changed++
        }
        return changed
    }

    @Test fun noAccountsFocusesAddProfileWithVisibleHalo() = runComposeUiTest {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val vm = HomeViewModel(newRepo(), null, scope)
            lateinit var focus: FocusManager
            setContent {
                LogrosTheme {
                    focus = LocalFocusManager.current
                    HomeScreen(vm, null, {}, {}, {}, {})
                }
            }
            waitFocused(HOME_ADD_PROFILE_TAG)
            val focused = snapshot(HOME_ADD_PROFILE_TAG)
            runOnIdle { focus.clearFocus() }
            waitForIdle()
            val unfocused = snapshot(HOME_ADD_PROFILE_TAG)
            val changed = changedPixels(focused, unfocused)
            assertTrue(changed > 300, "sin halo de foco: solo $changed pixeles cambian al enfocar")
        } finally {
            scope.cancel()
        }
    }

    @Test fun linkingFirstAccountMovesFocusToItsCard() {
        val repo = newRepo()
        withScreen(repo) {
            waitFocused(HOME_ADD_PROFILE_TAG)
            runBlocking { repo.upsertAccount(account(Platform.STEAM)) }
            waitFocused(homeProfileTag(Platform.STEAM))
            onNodeWithTag(HOME_ADD_PROFILE_TAG).assertDoesNotExist()
        }
    }

    /**
     * En una pantalla baja, bajar a las portadas desplaza el destacado fuera de la vista con el halo de la portada
     * entero a la vista; volver a subir a «Ver logros» enseña el destacado entero (saludo incluido), no solo el botón.
     * Aquí el destacado y la tarjeta de progreso caben juntos: la tarjeta no es una parada y abajo van las portadas.
     */
    @Test fun shortScreenKeepsHaloInViewAndShowsWholeHeroGoingUp() = runComposeUiTest {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val vm = HomeViewModel(seeded(), null, scope)
            lateinit var focus: FocusManager
            setContent {
                LogrosTheme {
                    focus = LocalFocusManager.current
                    Box(Modifier.size(960.dp, 400.dp)) { HomeScreen(vm, null, {}, {}, {}, {}) }
                }
            }
            waitForTag(homeRecentTag(alfa))
            waitFocused(HOME_FEATURED_OPEN_TAG)
            val root = onNodeWithTag(HOME_ROOT_TAG).getUnclippedBoundsInRoot()
            fun heroTop() = onNodeWithTag(HOME_FEATURED_TAG).getUnclippedBoundsInRoot().top
            runOnIdle { focus.moveFocus(FocusDirection.Down) }
            waitFocused(homeRecentTag(alfa))
            waitUntil(timeoutMillis = 5_000) {
                val cover = onNodeWithTag(homeRecentTag(alfa)).getUnclippedBoundsInRoot()
                cover.bottom + GlowHaloWidth <= root.bottom && cover.top - GlowHaloWidth >= root.top
            }
            assertTrue(heroTop() < root.top, "las portadas tendrían que haber desplazado el destacado")
            runOnIdle { focus.moveFocus(FocusDirection.Up) }
            waitFocused(HOME_FEATURED_OPEN_TAG)
            waitUntil(timeoutMillis = 5_000) { heroTop() >= root.top }
            onNodeWithText("Hola, user-PSN").assertIsDisplayed()
        } finally {
            scope.cancel()
        }
    }
}
