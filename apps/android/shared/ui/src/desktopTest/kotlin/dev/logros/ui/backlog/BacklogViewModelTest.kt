package dev.logros.ui.backlog

import dev.logros.core.metrics.Progress
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.rust.testing.openTestCore
import dev.logros.data.settings.InMemorySettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalCoroutinesApi::class)
class BacklogViewModelTest {
    private suspend fun <T> StateFlow<T>.await(cond: (T) -> Boolean): T =
        withContext(Dispatchers.Default.limitedParallelism(1)) { withTimeout(10_000) { first(cond) } }

    @Test fun unconfiguredCatalogShowsSettingsPrompt() = runTest {
        val store = BacklogStore(InMemorySettingsStore())
        val vm = BacklogViewModel(store, backgroundScope, catalog = BacklogCatalog.Unconfigured)
        runCurrent()

        assertFalse(vm.state.value.igdbConfigured)
        assertEquals(SEARCH_UNCONFIGURED_TEXT, vm.state.value.searchStatus)
    }

    @Test fun debouncedSearchCancelsPreviousQueryAndRunsLatest() = runTest {
        val queries = mutableListOf<String>()
        val catalog = BacklogCatalog.from(
            isConfigured = { true },
            search = { q ->
                queries.add(q)
                listOf(BacklogTitle(99, "Resultado $q", platforms = listOf("Steam")))
            },
            details = { null },
        )
        val store = BacklogStore(InMemorySettingsStore())
        val vm = BacklogViewModel(
            store = store,
            scope = backgroundScope,
            catalog = catalog,
            searchDebounce = 200.milliseconds,
        )
        runCurrent()

        vm.onSearchQueryChange("Por")
        advanceTimeBy(100)
        runCurrent()
        vm.onSearchQueryChange("Portal")
        advanceTimeBy(250)
        runCurrent()

        assertEquals(listOf("Portal"), queries)
        assertEquals("Resultados para «Portal»", vm.state.value.searchStatus)
        assertEquals(1, vm.state.value.searchResults.size)
        assertEquals("Resultado Portal", vm.state.value.searchResults.single().name)
    }

    @Test fun searchNowHandlesErrorsAndAllowsRetry() = runTest {
        var shouldFail = true
        val catalog = BacklogCatalog.from(
            isConfigured = { true },
            search = {
                if (shouldFail) throw IllegalStateException("network down")
                listOf(BacklogTitle(7, "Hades"))
            },
            details = { null },
        )
        val vm = BacklogViewModel(
            store = BacklogStore(InMemorySettingsStore()),
            scope = backgroundScope,
            catalog = catalog,
            searchDebounce = 500.milliseconds,
        )
        runCurrent()

        vm.onSearchQueryChange("Hades")
        vm.searchNow()
        runCurrent()
        assertEquals(SEARCH_ERROR_TEXT, vm.state.value.searchStatus)
        assertTrue(vm.state.value.searchResults.isEmpty())

        shouldFail = false
        vm.searchNow()
        runCurrent()
        assertEquals("Resultados para «Hades»", vm.state.value.searchStatus)
        assertEquals(listOf(7L), vm.state.value.searchResults.map { it.id })
    }

    @Test fun initialQueryOpensSearchTabAndRunsImmediately() = runTest {
        val catalog = BacklogCatalog.from(
            isConfigured = { true },
            search = { q -> listOf(BacklogTitle(42, q)) },
            details = { null },
        )
        val vm = BacklogViewModel(
            store = BacklogStore(InMemorySettingsStore()),
            scope = backgroundScope,
            catalog = catalog,
            initialQuery = "Hollow Knight",
        )
        runCurrent()

        assertEquals(BacklogTab.SEARCH, vm.state.value.tab)
        assertEquals("Hollow Knight", vm.state.value.searchQuery)
        assertEquals(listOf("Hollow Knight"), vm.state.value.searchResults.map { it.name })
    }

    @Test fun filteringAndSortingUpdateRowsAndResetFilterWhenRemoved() = runTest {
        val store = BacklogStore(InMemorySettingsStore())
        store.save(BacklogEntry(BacklogTitle(1, "Zelda"), "PlayStation"))
        store.save(BacklogEntry(BacklogTitle(2, "Alan Wake"), "Steam"))
        store.save(BacklogEntry(BacklogTitle(3, "Cuphead"), null))

        val vm = BacklogViewModel(store, backgroundScope)
        runCurrent()

        assertEquals(listOf(1L, 2L, 3L), vm.state.value.rows.map { it.entry.game.id })
        assertTrue(vm.state.value.canReorder)
        assertTrue(vm.state.value.rows.first().isNextToPlay)

        vm.cycleSort() // ALPHA
        assertEquals(BacklogSort.ALPHA, vm.state.value.sort)
        assertEquals(listOf(2L, 3L, 1L), vm.state.value.rows.map { it.entry.game.id })
        assertFalse(vm.state.value.canReorder)

        vm.cycleSort() // PLATFORM
        assertEquals(BacklogSort.PLATFORM, vm.state.value.sort)
        assertEquals(listOf(1L, 2L, 3L), vm.state.value.rows.map { it.entry.game.id })

        vm.cycleSort() // PRIORITY
        vm.setFilter(BacklogFilter.OnPlatform(Platform.STEAM))
        assertEquals(listOf(2L), vm.state.value.rows.map { it.entry.game.id })

        vm.removeEntry(2L)
        runCurrent()
        assertEquals(BacklogFilter.All, vm.state.value.filter)
        assertEquals(listOf(1L, 3L), vm.state.value.rows.map { it.entry.game.id })
    }

    @Test fun editorChecksSteamAndLibraryAchievementsAndSavesToList() = openTestCore().use { core ->
        runTest {
            val steamKey = GameKey(Platform.STEAM, "620")
            core.achievements.saveGameSummary(
                Game(steamKey, "Portal 2", null, null, null, null, null),
                null,
                null,
                Progress(12, 51),
            )
            val store = BacklogStore(core.settings)
            val vm = BacklogViewModel(
                store = store,
                scope = backgroundScope,
                steamCatalog = BacklogSteamCatalog { SteamAchievementEvidence(total = 51) },
                gamesRepo = core.achievements,
            )
            vm.state.await { it.loaded }

            val portal = BacklogTitle(25, "Portal 2", year = "2011", steamAppId = 620u)
            vm.selectTab(BacklogTab.SEARCH)
            vm.openEditor(portal)

            val editorState = vm.state.await { state ->
                val sheet = state.sheet as? BacklogSheet.Editor
                sheet != null && !sheet.state.achievementsLoading
            }
            val editor = assertIs<BacklogSheet.Editor>(editorState.sheet).state
            assertEquals(steamKey, editor.trackedGameKey)
            assertTrue(editor.achievementsStatus.contains("51 logros confirmados en la tienda"))
            assertTrue(editor.achievementsStatus.contains("Steam · 51 logros en tu biblioteca"))

            vm.selectEditorPlatform(Platform.STEAM)
            vm.saveEditor()

            val afterSave = vm.state.await { it.sheet == null && it.rows.size == 1 }
            assertEquals(BacklogTab.LIST, afterSave.tab)
            assertEquals(steamKey, afterSave.rows.single().trackedGameKey)
            assertEquals("En biblioteca · 12/51", afterSave.rows.single().trackedCaption)
        }
    }

    @Test fun infoLoadsDetailsTranslatesSummaryAndSwitchesToEditor() = runTest {
        val details = BacklogGameDetails(
            id = 25,
            name = "Portal 2",
            year = "2011",
            releaseDate = "2011-04-18",
            platforms = listOf("Steam", "PlayStation 3"),
            summary = "Puzzle game",
            genres = listOf("Puzzle"),
            developers = listOf("Valve"),
            publishers = listOf("Valve"),
            images = listOf("https://img.example/1.jpg", "https://img.example/2.jpg"),
            steamAppId = 620u,
            igdbSlug = "portal-2",
        )
        val catalog = BacklogCatalog.from(
            isConfigured = { true },
            search = { emptyList() },
            details = { id -> if (id == 25L) details else null },
        )
        val vm = BacklogViewModel(
            store = BacklogStore(InMemorySettingsStore()),
            scope = backgroundScope,
            catalog = catalog,
            translator = BacklogDescriptionTranslator { "Juego de puzles" },
        )
        runCurrent()

        vm.openInfo(BacklogTitle(25, "Portal 2"))
        runCurrent()

        val info = assertIs<BacklogSheet.Info>(vm.state.value.sheet).state
        assertFalse(info.loading)
        assertEquals("Lanzamiento · 18/4/2011", info.releaseLine)
        assertEquals("Juego de puzles", info.displaySummary)
        assertEquals("https://img.example/1.jpg", info.currentImageUrl)

        vm.stepInfoImage(1)
        assertEquals(1, assertIs<BacklogSheet.Info>(vm.state.value.sheet).state.selectedImageIndex)
        vm.stepInfoImage(1)
        assertEquals(0, assertIs<BacklogSheet.Info>(vm.state.value.sheet).state.selectedImageIndex)

        vm.switchSheetToEditor()
        runCurrent()
        val editor = assertIs<BacklogSheet.Editor>(vm.state.value.sheet).state
        assertEquals(25L, editor.title.id)
        assertEquals(620u, editor.title.steamAppId)

        vm.switchSheetToInfo()
        runCurrent()
        assertIs<BacklogSheet.Info>(vm.state.value.sheet)
    }

    @Test fun infoKeepsOriginalSummaryWhenTranslationFails() = runTest {
        val details = BacklogGameDetails(
            id = 25,
            name = "Portal 2",
            summary = "Original summary",
        )
        val catalog = BacklogCatalog.from(
            isConfigured = { true },
            search = { emptyList() },
            details = { details },
        )
        val vm = BacklogViewModel(
            store = BacklogStore(InMemorySettingsStore()),
            scope = backgroundScope,
            catalog = catalog,
            translator = BacklogDescriptionTranslator { throw IllegalStateException("offline") },
        )
        runCurrent()

        vm.openInfo(BacklogTitle(25, "Portal 2"))
        runCurrent()

        val info = assertIs<BacklogSheet.Info>(vm.state.value.sheet).state
        assertEquals("Original summary", info.displaySummary)
        assertNull(info.translatedSummary)
    }
}
