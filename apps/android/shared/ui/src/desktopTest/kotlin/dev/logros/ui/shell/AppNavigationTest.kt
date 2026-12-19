package dev.logros.ui.shell

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import dev.logros.ui.design.COMPLETION_SEAL_TAG
import dev.logros.core.metrics.Progress
import dev.logros.core.model.Account
import dev.logros.core.model.Achievement
import dev.logros.core.model.AchievementGroup
import dev.logros.core.model.AchievementKey
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.Unlock
import dev.logros.core.rust.testing.openTestCore
import dev.logros.data.art.ArtStatus
import dev.logros.data.secrets.SecretKeys
import dev.logros.ui.settings.SETTINGS_SGDB_FIELD_TAG
import dev.logros.ui.settings.SETTINGS_SGDB_EDIT_TAG
import dev.logros.ui.settings.SETTINGS_SGDB_REMOVE_TAG
import dev.logros.ui.settings.SETTINGS_SGDB_SAVE_TAG
import androidx.compose.ui.test.performTextInput
import dev.logros.data.repo.AchievementRepository
import dev.logros.data.repo.SyncError
import dev.logros.data.repo.SyncErrorKind
import dev.logros.data.secrets.InMemorySecretStore
import dev.logros.data.settings.InMemorySettingsStore
import dev.logros.data.settings.SettingsStore
import dev.logros.data.sync.SyncEngine
import dev.logros.ui.AppContent
import dev.logros.ui.testing.FakeAccountService
import dev.logros.ui.testing.FakeSyncEngine
import dev.logros.ui.games.gameRowTag
import dev.logros.ui.games.achievementRowTag
import dev.logros.ui.games.parts.DETAIL_REVEAL_BUTTON_TAG
import dev.logros.ui.games.parts.DETAIL_PANEL_TAG
import dev.logros.ui.home.HOME_ADD_PROFILE_TAG
import dev.logros.ui.home.HOME_FEATURED_OPEN_TAG
import dev.logros.ui.home.HOME_FEATURED_TAG
import dev.logros.ui.home.homeProfileTag
import dev.logros.ui.home.homeRecentTag
import dev.logros.ui.settings.SETTINGS_SYNC_NOW_TAG
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import dev.logros.ui.profile.profileActivityTag
import dev.logros.ui.secondary.CompanionContent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.requestFocus
import kotlin.time.Duration.Companion.hours
import dev.logros.ui.nav.Dest
import dev.logros.ui.nav.Navigator
import dev.logros.ui.nav.Section
import dev.logros.ui.nav.sectionOf
import dev.logros.ui.settings.AppearanceRepository
import dev.logros.ui.settings.settingsAccentTag
import dev.logros.ui.settings.settingsModeTag
import dev.logros.ui.theme.AccentColor
import dev.logros.ui.theme.ThemeMode
import androidx.compose.ui.semantics.getOrNull
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant

@OptIn(ExperimentalTestApi::class)
class AppNavigationTest {
    private val t0 = Instant.fromEpochMilliseconds(10_000_000)
    private val alfa = GameKey(Platform.PSN, "1")
    private val beta = GameKey(Platform.PSN, "2")

    private fun account(p: Platform) = Account(p, "id-${p.name}", "user-${p.name}", null, emptyMap())

    /** La app entera, con su propio tema (sin envolverla en uno), sobre [settings] y con las cuentas de [accounts]. */
    private fun withApp(
        withAlert: Boolean = false,
        settings: SettingsStore = InMemorySettingsStore(),
        accounts: List<Platform> = listOf(Platform.PSN, Platform.STEAM),
        secrets: InMemorySecretStore = InMemorySecretStore(),
        engineOf: (AchievementRepository) -> SyncEngine = { FakeSyncEngine() },
        onCompanionContent: ((CompanionContent) -> Unit)? = null,
        block: ComposeUiTest.(AchievementRepository, Navigator) -> Unit,
    ) = openTestCore().use { core ->
        val repo = core.achievements
        runBlocking {
            accounts.forEach { repo.upsertAccount(account(it)) }
            repo.saveGameSummary(Game(alfa, "Alfa", null, null, null, null, null), null, t0, Progress(5, 10))
            repo.saveGameSummary(Game(beta, "Beta", null, null, null, null, null), null, t0 - 1.hours, Progress(1, 10))
            if (withAlert) repo.setSyncError(Platform.PSN, SyncError(SyncErrorKind.UNAUTHORIZED, "Sesión caducada", t0))
        }
        runComposeUiTest {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val navigator = Navigator(Dest.Home)
            try {
                setContent {
                    AppContent(
                        repo = repo, engine = engineOf(repo), accountService = FakeAccountService(),
                        secrets = secrets, settings = settings, appScope = scope, cache = null,
                        navigator = navigator, prefs = core.preferences, tierLists = core.tierLists,
                        onCompanionContent = onCompanionContent,
                    )
                }
                block(repo, navigator)
            } finally {
                runBlocking { scope.coroutineContext.job.cancelAndJoin() }
            }
        }
    }

    private fun ComposeUiTest.waitDest(navigator: Navigator, d: Dest) =
        waitUntil(timeoutMillis = 10_000) { navigator.current.value == d }

    @Test fun companionFollowsTheActiveGroupAndAchievement() {
        val companion = MutableStateFlow(CompanionContent())
        withApp(onCompanionContent = { companion.value = it }) { repo, navigator ->
            val groups = listOf(AchievementGroup(alfa, "base", "Base", true), AchievementGroup(alfa, "dlc", "Extra", false))
            val achievements = groups.map { group ->
                Achievement(AchievementKey(alfa, group.groupId), group.groupId, group.name, "Descripción",
                    null, null, null, null, false, 0)
            }
            runBlocking {
                repo.saveGameDetail(Game(alfa, "Alfa", null, null, null, null, null), groups, achievements, emptyList(), t0, null)
            }
            openSection(Section.GAMES)
            waitFocused(gameRowTag(alfa))
            waitUntil(timeoutMillis = 10_000) { companion.value.libraryGame?.key == alfa }
            onNodeWithTag(gameRowTag(alfa)).performClick()
            waitUntil(timeoutMillis = 10_000) { companion.value.selectedAchievement == achievements.first().key }
            onNodeWithTag(DETAIL_PANEL_TAG).assertDoesNotExist()
            onNode(isFocused()).performKeyInput { pressKey(Key.PageDown) }
            waitUntil(timeoutMillis = 10_000) {
                companion.value.detail?.selectedTab == 1 && companion.value.selectedAchievement == achievements.last().key
            }
            pressBack()
            waitDest(navigator, Dest.Games)
            waitUntil(timeoutMillis = 10_000) { companion.value.detailKey == null && companion.value.libraryGame?.key == alfa }
        }
    }

    private fun ComposeUiTest.waitAnyFocus() =
        waitUntil(timeoutMillis = 10_000) { onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty() }

    @Test fun globalSearchOpensLibraryResultsAndPassesCatalogQueryToBacklog() = withApp { _, nav ->
        onNodeWithTag(GLOBAL_SEARCH_TAG).performClick()
        onNodeWithTag("search-games.query").performTextInput("Álfa")
        val result = "search-games.result.${alfa.platform}.${alfa.externalId}"
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(result).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag(result).performClick()
        waitDest(nav, Dest.GameDetail(alfa))

        onNodeWithTag(GLOBAL_SEARCH_TAG).performClick()
        onNodeWithTag("search-games.query").performTextInput("Lost Odyssey")
        onNodeWithText("Buscar en IGDB").performClick()
        waitDest(nav, Dest.Backlog("Lost Odyssey"))
    }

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

    /** El foco está en un botón «Vincular»: solo los hay en la tarjeta de Cuentas de Ajustes. */
    private fun ComposeUiTest.waitFocusOnAccounts() = waitUntil(timeoutMillis = 10_000) {
        onAllNodes(isFocused()).fetchSemanticsNodes().firstOrNull()
            ?.config?.getOrNull(SemanticsProperties.Text)?.map { it.text } == listOf("Vincular")
    }

    private fun stored(settings: SettingsStore, key: String): String? = runBlocking { settings.observe(key).first() }

    /** Luminancia media de la ventana: con la paleta oscura queda muy por debajo de la mitad, con la clara muy por encima. */
    private fun ComposeUiTest.meanLuminance(): Float {
        val img = onRoot().captureToImage().toPixelMap()
        var sum = 0f
        var n = 0
        for (x in 0 until img.width step 4) for (y in 0 until img.height step 4) {
            sum += img[x, y].luminance()
            n++
        }
        return sum / n
    }

    /** Algún píxel de [tag] es [color] (los de dentro de un relleno lo son exactamente; se admite un poco de margen). */
    private fun ComposeUiTest.showsColor(tag: String, color: Color): Boolean {
        val img = onNodeWithTag(tag).captureToImage().toPixelMap()
        for (x in 0 until img.width) for (y in 0 until img.height) {
            val c = img[x, y]
            if (abs(c.red - color.red) < 0.02f && abs(c.green - color.green) < 0.02f && abs(c.blue - color.blue) < 0.02f) {
                return true
            }
        }
        return false
    }

    /** Inicio, Juegos o Ajustes desde la barra lateral (Perfiles no tiene elemento: [openProfilesSection]). */
    private fun ComposeUiTest.openSection(s: Section) {
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(sidebarTag(s)).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag(sidebarTag(s)).performClick()
    }

    /** A la sección Perfiles se llega con L2/R2 (aquí Ctrl+AvPág desde Estadísticas). */
    private fun ComposeUiTest.openProfilesSection(navigator: Navigator) {
        openSection(Section.STATS)
        waitUntil(timeoutMillis = 10_000) { navigator.section.value == Section.STATS }
        waitAnyFocus()
        nextSection()
        waitUntil(timeoutMillis = 10_000) { navigator.section.value == Section.PROFILES }
    }

    /** Como con el mando: la tarjeta de la plataforma en el Inicio (más abajo, en el resumen) enfocada y A. */
    private fun ComposeUiTest.openProfile(navigator: Navigator, p: Platform) {
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(homeProfileTag(p)).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag(homeProfileTag(p)).performScrollTo().requestFocus()
        waitFocused(homeProfileTag(p))
        onNode(isFocused()).performKeyInput { pressKey(Key.Enter) }
        waitDest(navigator, Dest.Profile(p))
        waitAnyFocus()
    }

    /** El destacado del Inicio muestra [title] (sin logo, el título va en texto). */
    private fun ComposeUiTest.waitFeatured(title: String) = waitUntil(timeoutMillis = 10_000) {
        onAllNodes(hasText(title) and hasAnyAncestor(hasTestTag(HOME_FEATURED_TAG))).fetchSemanticsNodes().isNotEmpty()
    }

    @Test fun savingNewSgdbKeyClearsInvalidStatus() {
        val settings = InMemorySettingsStore()
        runBlocking { settings.put(ArtStatus.SETTING_KEY, ArtStatus.INVALID_KEY.name) }
        val secrets = InMemorySecretStore()
        withApp(settings = settings, secrets = secrets) { _, _ ->
            openSection(Section.SETTINGS)
            onNodeWithTag(SETTINGS_SGDB_EDIT_TAG).performScrollTo().performClick()
            onNodeWithTag(SETTINGS_SGDB_FIELD_TAG).performScrollTo().performTextInput("nueva")
            onNodeWithTag(SETTINGS_SGDB_SAVE_TAG).performScrollTo().performClick()
            waitUntil(timeoutMillis = 10_000) { stored(settings, ArtStatus.SETTING_KEY) == null }
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Conectado").fetchSemanticsNodes().isNotEmpty() }
            assertTrue(onAllNodesWithText("Clave no válida").fetchSemanticsNodes().isEmpty())
        }
    }

    @Test fun removingSgdbKeyClearsStatusAndShowsNothing() {
        val settings = InMemorySettingsStore()
        runBlocking { settings.put(ArtStatus.SETTING_KEY, ArtStatus.INVALID_KEY.name) }
        val secrets = InMemorySecretStore().also { runBlocking { it.put(SecretKeys.SGDB_API_KEY, "vieja") } }
        withApp(settings = settings, secrets = secrets) { _, _ ->
            openSection(Section.SETTINGS)
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Clave no válida").fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag(SETTINGS_SGDB_REMOVE_TAG).performScrollTo().performClick()
            waitUntil(timeoutMillis = 10_000) { stored(settings, ArtStatus.SETTING_KEY) == null }
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Sin conectar").fetchSemanticsNodes().isNotEmpty() }
            assertTrue(onAllNodesWithText("Clave no válida").fetchSemanticsNodes().isEmpty())
            assertTrue(onAllNodesWithText("Conectado").fetchSemanticsNodes().isEmpty())
            assertEquals(null, runBlocking { secrets.get(SecretKeys.SGDB_API_KEY) })
        }
    }

    /**
     * Una clave guardada mientras otra sincronización está en curso (que ya no la usará si su fase de arte empezó sin
     * clave) no espera a la siguiente periódica: al terminar la que corre lanza la fase dedicada de arte.
     */
    @Test fun newSgdbKeyDuringASyncSyncsAgainWhenItEnds() {
        val settings = InMemorySettingsStore()
        runBlocking { settings.put(ArtStatus.SETTING_KEY, ArtStatus.INVALID_KEY.name) }
        val gate = CompletableDeferred<Unit>()
        val runs = AtomicInteger()
        val artRuns = AtomicInteger()
        val engine = FakeSyncEngine(
            onSyncAll = {
                if (runs.incrementAndGet() == 1) gate.await()
                emptyMap()
            },
            onSyncArtOnly = { artRuns.incrementAndGet() },
        )
        val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            withApp(
                settings = settings,
                engineOf = { engine },
            ) { _, _ ->
                background.launch { engine.syncAll() }
                waitUntil(timeoutMillis = 10_000) { engine.isSyncing.value }
                openSection(Section.SETTINGS)
                onNodeWithTag(SETTINGS_SGDB_EDIT_TAG).performScrollTo().performClick()
                onNodeWithTag(SETTINGS_SGDB_FIELD_TAG).performScrollTo().performTextInput("nueva")
                onNodeWithTag(SETTINGS_SGDB_SAVE_TAG).performScrollTo().performClick()
                waitUntil(timeoutMillis = 10_000) { stored(settings, ArtStatus.SETTING_KEY) == null }
                Thread.sleep(300)
                assertEquals(0, artRuns.get())
                gate.complete(Unit)
                waitUntil(timeoutMillis = 10_000) { artRuns.get() == 1 }
                assertEquals(1, runs.get())
            }
        } finally {
            gate.complete(Unit)
            runBlocking { background.coroutineContext.job.cancelAndJoin() }
        }
    }

    /**
     * Como [newSgdbKeyDuringASyncSyncsAgainWhenItEnds], pero con la sincronización lanzada con «Sincronizar ahora»: la
     * descarga de arte espera también a que acabe la del controlador, sin re-sincronizar las cuentas.
     */
    @Test fun newSgdbKeyDuringSyncNowSyncsAgainWhenItEnds() {
        val settings = InMemorySettingsStore()
        val gate = CompletableDeferred<Unit>()
        val runs = AtomicInteger()
        val artRuns = AtomicInteger()
        val secrets = InMemorySecretStore()
        val engine = FakeSyncEngine(
            onSyncAll = {
                if (runs.incrementAndGet() == 1) gate.await()
                emptyMap()
            },
            onSyncArtOnly = { artRuns.incrementAndGet() },
        )
        try {
            withApp(
                settings = settings,
                secrets = secrets,
                engineOf = { engine },
            ) { _, nav ->
                openSection(Section.SETTINGS)
                waitDest(nav, Dest.Settings)
                onNodeWithTag(SETTINGS_SYNC_NOW_TAG).performScrollTo().performClick()
                waitUntil(timeoutMillis = 10_000) { runs.get() == 1 }
                onNodeWithTag(SETTINGS_SGDB_EDIT_TAG).performScrollTo().performClick()
                onNodeWithTag(SETTINGS_SGDB_FIELD_TAG).performScrollTo().performTextInput("nueva")
                onNodeWithTag(SETTINGS_SGDB_SAVE_TAG).performScrollTo().performClick()
                waitUntil(timeoutMillis = 10_000) { runBlocking { secrets.get(SecretKeys.SGDB_API_KEY) } == "nueva" }
                Thread.sleep(300)
                assertEquals(0, artRuns.get())
                gate.complete(Unit)
                waitUntil(timeoutMillis = 10_000) { artRuns.get() == 1 }
                assertEquals(1, runs.get())
            }
        } finally {
            gate.complete(Unit)
        }
    }

    @Test fun startsOnHome() = withApp { _, nav ->
        waitFocused(HOME_FEATURED_OPEN_TAG)
        assertEquals(Dest.Home, nav.current.value)
    }

    /** R1 cambia el destacado, A lo abre y B vuelve: el destacado sigue siendo el segundo y el foco, en «Ver logros». */
    @Test fun backFromGameRestoresFocusAndFeatured() = withApp { _, nav ->
        waitFocused(HOME_FEATURED_OPEN_TAG)
        waitFeatured("Alfa")
        onNode(isFocused()).performKeyInput { pressKey(Key.PageDown) }
        waitFeatured("Beta")
        onNode(isFocused()).performKeyInput { pressKey(Key.Enter) }
        waitDest(nav, Dest.GameDetail(beta))
        waitAnyFocus()
        pressBack()
        waitDest(nav, Dest.Home)
        waitFocused(HOME_FEATURED_OPEN_TAG)
        waitFeatured("Beta")
    }

    /** Sin cuentas, «Agregar perfil» del Inicio lleva a Ajustes con el foco en Cuentas. */
    @Test fun addProfileOnHomeOpensSettingsAtAccounts() = withApp(accounts = emptyList()) { _, nav ->
        waitFocused(HOME_ADD_PROFILE_TAG)
        onNode(isFocused()).performKeyInput { pressKey(Key.Enter) }
        waitDest(nav, Dest.Settings)
        waitFocusOnAccounts()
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

    @Test fun syncErrorShowsIndicatorOnSettingsNotOnHome() {
        val secrets = InMemorySecretStore().also { runBlocking { it.put(SecretKeys.PSN_TOKENS, "token") } }
        withApp(withAlert = true, secrets = secrets) { _, nav ->
            waitFocused(HOME_FEATURED_OPEN_TAG)
            assertTrue(onAllNodesWithText("Volver a vincular").fetchSemanticsNodes().isEmpty())
            onNodeWithTag(SIDEBAR_SETTINGS_ALERT_TAG, useUnmergedTree = true).assertExists()
            openSection(Section.SETTINGS)
            waitDest(nav, Dest.Settings)
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Sesión caducada").fetchSemanticsNodes().isNotEmpty() }
        }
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
        waitFocused(HOME_FEATURED_OPEN_TAG)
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
        waitFocused(HOME_FEATURED_OPEN_TAG)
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
        waitFocused(HOME_FEATURED_OPEN_TAG)
        onNodeWithTag(homeProfileTag(Platform.STEAM)).performScrollTo().requestFocus()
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
        waitDest(nav, Dest.HallOfFame)
        waitAnyFocus()
        prevSection()
        waitDest(nav, Dest.GameDetail(alfa))
    }

    @Test fun leavingSectionDiscardsLinkFlow() = withApp { _, nav ->
        openSection(Section.SETTINGS)
        waitDest(nav, Dest.Settings)
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Vincular").fetchSemanticsNodes().isNotEmpty() }
        onAllNodesWithText("Vincular")[0].performScrollTo().performClick()
        waitDest(nav, Dest.LinkRa)
        waitAnyFocus()
        openSection(Section.GAMES)
        waitDest(nav, Dest.Games)
        waitAnyFocus()
        openSection(Section.SETTINGS)
        waitDest(nav, Dest.Settings)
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
        waitFocusOnAccounts()
        openSection(Section.GAMES)
        waitDest(nav, Dest.Games)
        waitAnyFocus()
        openSection(Section.SETTINGS)
        waitDest(nav, Dest.Settings)
        waitFocused(settingsModeTag(ThemeMode.SYSTEM))
    }

    @Test fun detailRemembersTabSortAndFocusAcrossSections() = withApp { repo, nav ->
        val groups = listOf(AchievementGroup(alfa, "base", "Base", true), AchievementGroup(alfa, "dlc", "Expansión", false))
        val achievements = (0..4).map { i ->
            Achievement(AchievementKey(alfa, "$i"), if (i == 0) "base" else "dlc", "Logro $i", "Descripción $i",
                null, null, null, i.toDouble(), i == 3, i)
        }
        runBlocking { repo.saveGameDetail(Game(alfa, "Alfa", null, null, null, null, null), groups, achievements, emptyList(), t0, null) }
        openSection(Section.GAMES)
        waitFocused(gameRowTag(alfa))
        onNodeWithTag(gameRowTag(alfa)).performClick()
        waitFocused(achievementRowTag(achievements.first().key))
        onNode(isFocused()).performKeyInput { pressKey(Key.PageDown) }
        waitFocused(achievementRowTag(achievements[1].key))
        onNode(isFocused()).performKeyInput { pressKey(Key.F2) }
        onNodeWithText("Ocultar ganados").performClick()
        val third = achievementRowTag(achievements[3].key)
        onNodeWithTag(third).requestFocus()
        waitFocused(third)
        onNodeWithTag(DETAIL_REVEAL_BUTTON_TAG).performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Descripción 3").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag(third).requestFocus()
        waitFocused(third)
        nextSection()
        waitDest(nav, Dest.HallOfFame)
        waitAnyFocus()
        prevSection()
        waitDest(nav, Dest.GameDetail(alfa))
        waitFocused(third)
        onNodeWithText("Orden: Rareza").assertIsDisplayed()
        waitSelected("detail-hide-earned", true)
        onNodeWithText("Descripción 3").assertIsDisplayed()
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

    @Test fun hallOfFameUpdatesWhenTheLastSubsetIsCompleted() = withApp(
        accounts = listOf(Platform.PSN, Platform.RETROACHIEVEMENTS),
    ) { repo, nav ->
        val key = GameKey(Platform.RETROACHIEVEMENTS, "3")
        val game = Game(key, "Gamma", null, null, null, null, null)
        val groups = listOf(AchievementGroup(key, "base", "Base", true), AchievementGroup(key, "extra", "Extra", false))
        val achievements = groups.map { group ->
            Achievement(AchievementKey(key, group.groupId), group.groupId, group.name, "",
                null, null, null, null, false, 0)
        }
        val unlocks = achievements.map { Unlock(it.key, t0, null) }
        runBlocking { repo.saveGameDetail(game, groups, achievements, unlocks.take(1), t0, t0) }

        openSection(Section.HALL_OF_FAME)
        waitDest(nav, Dest.HallOfFame)
        waitUntil(timeoutMillis = 10_000) {
            onAllNodesWithText("Aún no hay juegos con todos sus logros desbloqueados.").fetchSemanticsNodes().isNotEmpty()
        }
        runBlocking { repo.saveGameDetail(game, groups, achievements, unlocks, t0 + 1.hours, t0) }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(gameRowTag(key)).fetchSemanticsNodes().isNotEmpty() }
        onNode(hasTestTag(COMPLETION_SEAL_TAG) and hasAnyAncestor(hasTestTag(gameRowTag(key))), useUnmergedTree = true).assertIsDisplayed()
        onNodeWithText("2/2", useUnmergedTree = true).assertIsDisplayed()
        onNodeWithTag(gameRowTag(alfa)).assertDoesNotExist()
        onNodeWithTag(gameRowTag(key)).performClick()
        waitDest(nav, Dest.GameDetail(key))
        runOnIdle { nav.back() }
        waitDest(nav, Dest.HallOfFame)
        waitFocused(gameRowTag(key))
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
        waitDest(nav, Dest.HallOfFame)
        waitSelected(sidebarTag(Section.HALL_OF_FAME), true)
        waitAnyFocus()
        nextSection()
        waitDest(nav, Dest.Backlog())
        waitSelected(sidebarTag(Section.BACKLOG), true)
        waitAnyFocus()
        nextSection()
        waitDest(nav, Dest.TierLists)
        waitSelected(sidebarTag(Section.TIER_LISTS), true)
        waitAnyFocus()
        nextSection()
        waitDest(nav, Dest.Stats)
        waitSelected(sidebarTag(Section.STATS), true)
        waitAnyFocus()
        nextSection()
        waitDest(nav, Dest.Profile(Platform.PSN))
        waitSelected(sidebarProfileTag(Platform.PSN), true)
        waitSelected(sidebarProfileTag(Platform.STEAM), false)
        waitSelected(sidebarTag(Section.GAMES), false)
    }

    @Test fun tierListEditorBelongsToTierListsSection() = withApp { _, nav ->
        assertEquals(Section.TIER_LISTS, sectionOf(Dest.TierListEditor(7)))
        openSection(Section.TIER_LISTS)
        waitDest(nav, Dest.TierLists)
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Aún no tienes tier lists").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Nueva tier list").performClick()
        onNodeWithText("Nombre").performTextInput("Favoritos")
        onNodeWithText("Todas").performScrollTo().performClick()
        onNodeWithText("Steam").performClick()
        onNodeWithText("Crear").performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) {
            onAllNodesWithText("Favoritos").fetchSemanticsNodes().size == 1 &&
                onAllNodesWithText("Crear").fetchSemanticsNodes().isEmpty()
        }
        onNodeWithContentDescription("Opciones de Favoritos").performClick()
        onNodeWithText("Editar lista").performClick()
        onNodeWithText("Jugados").performScrollTo().performClick()
        onNodeWithText("Platinos").performClick()
        onNodeWithText("PlayStation").assertIsNotEnabled()
        onNodeWithText("Guardar").performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) {
            onAllNodesWithText("Platinos · PlayStation").fetchSemanticsNodes().isNotEmpty()
        }
        onNodeWithText("Favoritos").performClick()
        waitUntil(timeoutMillis = 10_000) { nav.current.value is Dest.TierListEditor }
        waitSelected(sidebarTag(Section.TIER_LISTS), true)
        runOnIdle { nav.back() }
        waitDest(nav, Dest.TierLists)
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

    @Test fun sidebarProfileOpensThatProfile() = withApp { _, nav ->
        waitUntil(timeoutMillis = 10_000) {
            onAllNodesWithTag(sidebarProfileTag(Platform.STEAM)).fetchSemanticsNodes().isNotEmpty()
        }
        onNodeWithTag(sidebarProfileTag(Platform.STEAM)).performClick()
        waitDest(nav, Dest.Profile(Platform.STEAM))
        assertEquals(Section.PROFILES, nav.section.value)
    }

    /** Volver por su fila al perfil que ya es la raíz de Perfiles recupera la sección como se dejó, foco incluido. */
    @Test fun sidebarProfileRowRestoresFocusOfSameProfile() = withApp { repo, nav ->
        val gamma = GameKey(Platform.STEAM, "3")
        val delta = GameKey(Platform.STEAM, "4")
        runBlocking {
            repo.saveGameSummary(Game(gamma, "Gamma", null, null, null, null, null), null, t0, Progress(2, 10))
            repo.saveGameSummary(Game(delta, "Delta", null, null, null, null, null), null, t0 - 1.hours, Progress(3, 10))
        }
        waitUntil(timeoutMillis = 10_000) {
            onAllNodesWithTag(sidebarProfileTag(Platform.STEAM)).fetchSemanticsNodes().isNotEmpty()
        }
        onNodeWithTag(sidebarProfileTag(Platform.STEAM)).performClick()
        waitDest(nav, Dest.Profile(Platform.STEAM))
        waitFocused(profileActivityTag(gamma))
        onNodeWithTag(profileActivityTag(delta)).requestFocus()
        waitFocused(profileActivityTag(delta))
        openSection(Section.GAMES)
        waitDest(nav, Dest.Games)
        waitAnyFocus()
        onNodeWithTag(sidebarProfileTag(Platform.STEAM)).performClick()
        waitDest(nav, Dest.Profile(Platform.STEAM))
        waitFocused(profileActivityTag(delta))
    }

    @Test fun backAtProfilesRootReachedBySectionKeysDoesNothing() = withApp { _, nav ->
        openProfilesSection(nav)
        waitDest(nav, Dest.Profile(Platform.PSN))
        waitAnyFocus()
        pressBack()
        waitForIdle()
        assertEquals(Dest.Profile(Platform.PSN), nav.current.value)
        assertEquals(Section.PROFILES, nav.section.value)
    }

    @Test fun addProfileOpensSettingsAtAccounts() = withApp { _, nav ->
        waitAnyFocus()
        onNodeWithTag(SIDEBAR_ADD_PROFILE_TAG).performClick()
        waitDest(nav, Dest.Settings)
        waitFocusOnAccounts()
    }

    /** Ya en Ajustes, «Agregar perfil» lleva el foco a Cuentas una sola vez: la siguiente entrada empieza por el modo. */
    @Test fun addProfileOnSettingsFocusesAccountsOnce() = withApp { _, nav ->
        openSection(Section.SETTINGS)
        waitDest(nav, Dest.Settings)
        waitFocused(settingsModeTag(ThemeMode.SYSTEM))
        onNodeWithTag(SIDEBAR_ADD_PROFILE_TAG).performClick()
        waitFocusOnAccounts()
        assertEquals(Dest.Settings, nav.current.value)
        openSection(Section.GAMES)
        waitDest(nav, Dest.Games)
        waitAnyFocus()
        openSection(Section.SETTINGS)
        waitDest(nav, Dest.Settings)
        waitFocused(settingsModeTag(ThemeMode.SYSTEM))
    }

    /** El acento elegido se guarda y recolorea la app sin rehacer la pantalla ni mover el foco. */
    @Test fun changingAccentKeepsScreenAndFocus() {
        val settings = InMemorySettingsStore()
        withApp(settings = settings) { _, nav ->
            openSection(Section.SETTINGS)
            waitDest(nav, Dest.Settings)
            waitFocused(settingsModeTag(ThemeMode.SYSTEM))
            // El modo elegido va relleno del acento.
            assertTrue(showsColor(settingsModeTag(ThemeMode.SYSTEM), AccentColor.CIAN.fill))
            onNodeWithTag(settingsAccentTag(AccentColor.AZUL)).requestFocus()
            waitFocused(settingsAccentTag(AccentColor.AZUL))
            onNode(isFocused()).performKeyInput { pressKey(Key.Enter) }
            waitUntil(timeoutMillis = 10_000) { stored(settings, "appearance.accent") == "AZUL" }
            waitSelected(settingsAccentTag(AccentColor.AZUL), true)
            waitUntil(timeoutMillis = 10_000) { showsColor(settingsModeTag(ThemeMode.SYSTEM), AccentColor.AZUL.fill) }
            waitForIdle()
            assertEquals(Dest.Settings, nav.current.value)
            onNodeWithTag(settingsAccentTag(AccentColor.AZUL)).assertIsFocused()
        }
    }

    /** Partiendo de Claro (guardado), elegir Oscuro lo guarda y oscurece la app entera. */
    @Test fun darkModeChoiceAppliesDarkPalette() {
        val settings = InMemorySettingsStore()
        runBlocking { AppearanceRepository(settings).setMode(ThemeMode.LIGHT) }
        withApp(settings = settings) { _, nav ->
            openSection(Section.SETTINGS)
            waitDest(nav, Dest.Settings)
            waitFocused(settingsModeTag(ThemeMode.LIGHT))
            waitUntil(timeoutMillis = 10_000) { meanLuminance() > 0.5f }
            onNodeWithTag(settingsModeTag(ThemeMode.DARK)).performClick()
            waitUntil(timeoutMillis = 10_000) { stored(settings, "appearance.mode") == "DARK" }
            waitSelected(settingsModeTag(ThemeMode.DARK), true)
            waitUntil(timeoutMillis = 10_000) { meanLuminance() < 0.25f }
            assertEquals(Dest.Settings, nav.current.value)
        }
    }

    /** La fila de un perfil abierto desde el Inicio lleva a Perfiles con ese perfil (no se queda en el Inicio). */
    @Test fun sidebarProfileRowOfProfileOpenedOnHomeGoesToProfiles() = withApp { _, nav ->
        openProfile(nav, Platform.STEAM)
        assertEquals(Section.HOME, nav.section.value)
        onNodeWithTag(sidebarProfileTag(Platform.STEAM)).performClick()
        waitUntil(timeoutMillis = 10_000) { nav.section.value == Section.PROFILES }
        assertEquals(Dest.Profile(Platform.STEAM), nav.current.value)
        waitSelected(sidebarProfileTag(Platform.STEAM), true)
    }

    /** Dejar una pantalla de vincular cambiando de sección también la abandona: Ajustes vuelve a empezar por el modo. */
    @Test fun linkScreenLeftBySectionDoesNotFocusAccounts() = withApp { _, nav ->
        openSection(Section.SETTINGS)
        waitFocused(settingsModeTag(ThemeMode.SYSTEM))
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Vincular").fetchSemanticsNodes().isNotEmpty() }
        onAllNodesWithText("Vincular")[0].performScrollTo().performClick()
        waitDest(nav, Dest.LinkRa)
        waitAnyFocus()
        openSection(Section.GAMES)
        waitDest(nav, Dest.Games)
        waitAnyFocus()
        openSection(Section.SETTINGS)
        waitDest(nav, Dest.Settings)
        waitFocused(settingsModeTag(ThemeMode.SYSTEM))
    }

    /**
     * Hasta leer la apariencia guardada no se ve nada de la app (ni un tema supuesto que destelle); el primer fotograma
     * que se ve ya lleva el acento guardado.
     */
    @Test fun nothingIsShownUntilStoredAppearanceIsRead() {
        val stored = InMemorySettingsStore()
        runBlocking {
            AppearanceRepository(stored).setMode(ThemeMode.DARK)
            AppearanceRepository(stored).setAccent(AccentColor.VERDE)
        }
        val ready = MutableStateFlow(false)
        // Un almacén lento: nada sale de él hasta que [ready].
        val slow = object : SettingsStore {
            override fun observe(key: String): Flow<String?> = flow {
                ready.first { it }
                emitAll(stored.observe(key))
            }
            override suspend fun put(key: String, value: String?) = stored.put(key, value)
        }
        withApp(settings = slow) { _, _ ->
            repeat(5) {
                mainClock.advanceTimeBy(100)
                waitForIdle()
            }
            assertTrue(
                onAllNodesWithTag(sidebarTag(Section.HOME)).fetchSemanticsNodes().isEmpty(),
                "la app se ve antes de leer la apariencia",
            )
            ready.value = true
            // El elemento seleccionado de la barra lleva el borde del acento (en oscuro, el brillante).
            var firstShownGreen: Boolean? = null
            waitUntil(timeoutMillis = 10_000) {
                val shown = onAllNodesWithTag(sidebarTag(Section.HOME)).fetchSemanticsNodes().isNotEmpty()
                if (shown) firstShownGreen = showsColor(sidebarTag(Section.HOME), AccentColor.VERDE.bright)
                shown
            }
            assertEquals(true, firstShownGreen)
        }
    }

    /** De Juegos a Ajustes también se desliza: a mitad del deslizamiento se ven las dos pantallas. */
    @Test fun switchingFromGamesToSettingsSlides() = withApp { _, nav ->
        openSection(Section.GAMES)
        waitDest(nav, Dest.Games)
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(gameRowTag(alfa)).fetchSemanticsNodes().isNotEmpty() }
        waitAnyFocus()
        mainClock.autoAdvance = false
        onNodeWithTag(sidebarTag(Section.SETTINGS)).performClick()
        mainClock.advanceTimeBy(100)
        assertEquals(Dest.Settings, nav.current.value)
        assertTrue(onAllNodesWithTag(settingsModeTag(ThemeMode.SYSTEM)).fetchSemanticsNodes().isNotEmpty(), "sin Ajustes")
        assertTrue(onAllNodesWithTag(gameRowTag(alfa)).fetchSemanticsNodes().isNotEmpty(), "Juegos no se desliza")
        mainClock.autoAdvance = true
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(gameRowTag(alfa)).fetchSemanticsNodes().isEmpty() }
        waitFocused(settingsModeTag(ThemeMode.SYSTEM))
    }

    @Test fun sectionKeysSkipProfilesWithoutAccounts() = withApp(accounts = emptyList()) { _, nav ->
        openSection(Section.STATS)
        waitDest(nav, Dest.Stats)
        waitAnyFocus()
        nextSection()
        waitDest(nav, Dest.Settings)
        assertEquals(Section.SETTINGS, nav.section.value)
    }
}
