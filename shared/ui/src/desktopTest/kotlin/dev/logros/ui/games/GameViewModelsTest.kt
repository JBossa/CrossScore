package dev.logros.ui.games

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.logros.core.art.GameArt
import dev.logros.core.metrics.Progress
import dev.logros.core.model.Achievement
import dev.logros.core.model.AchievementGroup
import dev.logros.core.model.AchievementKey
import dev.logros.core.model.BASE_GROUP_ID
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.Unlock
import dev.logros.data.art.GameArtRepository
import dev.logros.data.db.LogrosDatabase
import dev.logros.data.repo.SqlAchievementRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant

class GameViewModelsTest {
    private val t1 = Instant.fromEpochMilliseconds(1_000_000)
    private val t2 = Instant.fromEpochMilliseconds(2_000_000)
    private val t3 = Instant.fromEpochMilliseconds(3_000_000)

    private fun newRepo(): SqlAchievementRepository {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        LogrosDatabase.Schema.create(driver)
        return SqlAchievementRepository(LogrosDatabase(driver))
    }

    private fun key(id: String, p: Platform = Platform.PSN) = GameKey(p, id)
    private fun game(k: GameKey, title: String = "Juego ${k.externalId}") = Game(k, title, null, null, null, null, null)

    private fun ach(g: GameKey, id: String, group: String = BASE_GROUP_ID, rarity: Double? = null, order: Int = id.hashCode()) =
        Achievement(AchievementKey(g, id), group, "A$id", "d", null, null, null, rarity, false, order)

    private suspend fun <T> kotlinx.coroutines.flow.StateFlow<T>.await(cond: (T) -> Boolean): T =
        // Tiempo real: el repositorio usa un dispatcher real y el reloj virtual de runTest saltaría el timeout.
        withContext(Dispatchers.Default.limitedParallelism(1)) { withTimeout(10_000) { first(cond) } }

    @Test
    fun listReactsToFilterAndSort() = runTest {
        val repo = newRepo()
        repo.saveGameSummary(game(key("1"), "Zeta"), null, t1, Progress(5, 10))
        repo.saveGameSummary(game(key("2"), "Alfa"), null, t2, Progress(0, 10))
        repo.saveGameSummary(game(key("3", Platform.XBOX), "Beta"), null, t3, Progress(10, 10))
        val vm = GameListViewModel(repo, null, backgroundScope)
        assertEquals(listOf("Beta", "Alfa", "Zeta"), vm.rows.await { it.size == 3 }.map { it.title })

        vm.cycleSort() // RECENT -> PERCENT
        assertEquals(GameSort.PERCENT, vm.query.value.sort)
        assertEquals(listOf("Beta", "Zeta", "Alfa"), vm.rows.await { it.first().title == "Beta" && it.last().title == "Alfa" }.map { it.title })
        vm.cycleSort() // PERCENT -> ALPHA
        assertEquals(listOf("Alfa", "Beta", "Zeta"), vm.rows.await { it.first().title == "Alfa" }.map { it.title })

        vm.setPlatform(Platform.PSN)
        assertEquals(listOf("Alfa", "Zeta"), vm.rows.await { it.size == 2 }.map { it.title })
        vm.setFilter(GameFilter.NOT_STARTED)
        assertEquals(listOf("Alfa"), vm.rows.await { it.size == 1 }.map { it.title })
        assertEquals(GameFilter.NOT_STARTED, vm.query.value.filter)
        assertEquals(Platform.PSN, vm.query.value.platform)
    }

    /**
     * La lista llega con la consulta con la que se calculó: cambiar de plataforma sin que cambien las filas (todas son de
     * esa plataforma) también da una lista nueva, y antes de leer el repositorio no hay lista (null, no vacía).
     */
    @Test
    fun listingCarriesItsQuery() = runTest {
        val repo = newRepo()
        repo.saveGameSummary(game(key("1"), "Zeta"), null, t1, Progress(5, 10))
        val vm = GameListViewModel(repo, null, backgroundScope)
        val first = vm.listing.await { it != null }!!
        assertEquals(GameListQuery(), first.query)
        assertEquals(listOf("Zeta"), first.rows.map { it.title })
        vm.setPlatform(Platform.PSN)
        val psn = vm.listing.await { it?.query?.platform == Platform.PSN }!!
        assertEquals(first.rows, psn.rows)
    }

    @Test
    fun listUpdatesWhenSyncSavesAGame() = runTest {
        val repo = newRepo()
        val vm = GameListViewModel(repo, null, backgroundScope)
        assertEquals(emptyList(), vm.rows.value)
        repo.saveGameSummary(game(key("9"), "Nuevo"), null, t1, Progress(1, 4))
        assertEquals(listOf("Nuevo"), vm.rows.await { it.isNotEmpty() }.map { it.title })
    }

    /** Juego con base (a, b, c) y un DLC (d); [unlocked] son ids base desbloqueados. */
    private suspend fun SqlAchievementRepository.seedTwoTabs(k: GameKey, unlocked: List<String>) {
        val groups = listOf(AchievementGroup(k, BASE_GROUP_ID, "Base", true), AchievementGroup(k, "001", "Pack", false))
        val achs = listOf(
            ach(k, "a", rarity = 50.0, order = 1), ach(k, "b", rarity = 5.0, order = 2),
            ach(k, "c", rarity = 20.0, order = 3), ach(k, "d", "001", rarity = 1.0, order = 4),
        )
        saveGameDetail(game(k), groups, achs, unlocked.map { Unlock(AchievementKey(k, it), t1, null) }, t2, t1)
    }

    @Test
    fun detailTabsAreClampedAndSortCycles() = runTest {
        val repo = newRepo()
        val k = key("1")
        repo.seedTwoTabs(k, listOf("a"))
        val vm = GameDetailViewModel(repo, k, backgroundScope, TimeZone.UTC, gamepad = false)
        assertEquals(2, vm.state.await { it != null }!!.tabs.size)
        assertEquals(AchievementSort.DATE, vm.state.value!!.sort)

        // Tras cada acción se fuerza un cambio observable posterior (cycleSort) para que el estado ya la haya procesado.
        vm.prevTab() // primera pestaña: no hace nada (con vuelta iría a la 1)
        vm.cycleSort()
        val a = vm.state.await { it?.sort == AchievementSort.RARITY }!!
        assertEquals(0, a.selectedTab)

        vm.nextTab()
        vm.cycleSort()
        val b = vm.state.await { it?.sort == AchievementSort.TYPE }!!
        assertEquals(1, b.selectedTab)

        vm.nextTab() // última pestaña: no hace nada (con vuelta iría a la 0)
        vm.cycleSort()
        val c = vm.state.await { it?.sort == AchievementSort.DATE }!!
        assertEquals(1, c.selectedTab)

        vm.prevTab()
        vm.cycleSort()
        val d = vm.state.await { it?.sort == AchievementSort.RARITY }!!
        assertEquals(0, d.selectedTab)

        vm.cycleSort()
        vm.cycleSort()
        vm.state.await { it?.sort == AchievementSort.DATE }

        vm.toggleHideEarned()
        val hidden = vm.state.await { it?.hideEarned == true }!!
        assertEquals(listOf("b", "c"), hidden.rows.map { it.key.externalId }.sorted())
        vm.toggleHideEarned()
        assertEquals(false, vm.state.await { it?.hideEarned == false }!!.hideEarned)
    }

    /** L1/R1 en autorrepetición: cada pulsación parte de la anterior aunque el estado todavía no la haya mostrado. */
    @Test
    fun quickTabMovesAccumulateAndReturnTheTarget() = runTest {
        val repo = newRepo()
        val k = key("1")
        val groups = listOf(
            AchievementGroup(k, BASE_GROUP_ID, "Base", true), AchievementGroup(k, "001", "Pack", false),
            AchievementGroup(k, "002", "Pack 2", false),
        )
        val achs = listOf(ach(k, "a", order = 1), ach(k, "d", "001", order = 2), ach(k, "e", "002", order = 3))
        repo.saveGameDetail(game(k), groups, achs, emptyList(), t2, t1)
        val vm = GameDetailViewModel(repo, k, backgroundScope, TimeZone.UTC, gamepad = true)
        vm.state.await { it != null }
        assertNull(vm.prevTab())
        assertEquals(1, vm.nextTab())
        assertEquals(2, vm.nextTab())
        assertNull(vm.nextTab())
        assertEquals(2, vm.state.await { it?.selectedTab == 2 }!!.selectedTab)
        assertNull(vm.selectTab(2))
        assertNull(vm.selectTab(3))
        assertEquals(0, vm.selectTab(0))
        assertEquals(1, vm.nextTab())
        assertEquals(1, vm.state.await { it?.selectedTab == 1 }!!.selectedTab)
    }

    @Test
    fun detailKeepsOptionsAcrossResync() = runTest {
        val repo = newRepo()
        val k = key("1")
        repo.seedTwoTabs(k, emptyList())
        val vm = GameDetailViewModel(repo, k, backgroundScope, TimeZone.UTC, gamepad = true)
        vm.state.await { it != null }
        vm.nextTab()
        vm.cycleSort()
        vm.state.await { it?.selectedTab == 1 && it.sort == AchievementSort.RARITY }

        // Nuevo desbloqueo en el DLC (pestaña 1) tras una resincronización.
        repo.saveGameDetail(
            game(k),
            listOf(AchievementGroup(k, BASE_GROUP_ID, "Base", true), AchievementGroup(k, "001", "Pack", false)),
            listOf(ach(k, "a", rarity = 50.0, order = 1), ach(k, "d", "001", rarity = 1.0, order = 4)),
            listOf(Unlock(AchievementKey(k, "d"), t3, null)), t3, t3,
        )
        val s = vm.state.await { it?.rows?.singleOrNull()?.earned == true }!!
        assertEquals(1, s.selectedTab)
        assertEquals(AchievementSort.RARITY, s.sort)
    }

    @Test
    fun detailOfMissingGameIsNull() = runTest {
        val repo = newRepo()
        val k = key("1")
        val vm = GameDetailViewModel(repo, k, backgroundScope, TimeZone.UTC, gamepad = false)
        // Acciones sobre un juego inexistente: no deben romper el flujo.
        vm.nextTab()
        vm.prevTab()
        vm.cycleSort()
        vm.toggleHideEarned()
        assertNull(repo.observeGameDetail(k).first())
        assertNull(vm.state.value)

        // El flujo sigue vivo: al aparecer el juego, el estado existe y conserva las opciones ya elegidas.
        repo.seedTwoTabs(k, listOf("a"))
        val s = vm.state.await { it != null }!!
        assertEquals(AchievementSort.RARITY, s.sort)
        assertEquals(true, s.hideEarned)

        // Si el juego desaparece, el estado vuelve a null (fallaría si un juego ausente se tradujera a un estado no nulo).
        repo.clearPlatform(k.platform)
        assertNull(vm.state.await { it == null })
    }

    @Test
    fun detailStartsFromInitialOptions() = runTest {
        val repo = newRepo()
        val k = key("1")
        repo.seedTwoTabs(k, listOf("a"))
        val vm = GameDetailViewModel(repo, k, backgroundScope, TimeZone.UTC, gamepad = true, initial = DetailOptions(tab = 1, sort = AchievementSort.RARITY))
        val ui = vm.state.await { it != null }!!
        assertEquals(1, ui.selectedTab)
        assertEquals(AchievementSort.RARITY, ui.sort)
        vm.setFocused(AchievementKey(k, "b"))
        assertEquals(AchievementKey(k, "b"), vm.options.value.focused)
    }

    private class FakeArtRepo : GameArtRepository {
        val art = MutableStateFlow<Map<GameKey, GameArt>>(emptyMap())
        override fun observeArt() = art
        override suspend fun gamesNeedingArt(now: Instant, retryNotFoundAfter: kotlin.time.Duration, limit: Int) = emptyList<Game>()
        override suspend fun saveFound(key: GameKey, art: GameArt, at: Instant) = Unit
        override suspend fun saveNotFound(key: GameKey, at: Instant) = Unit
        override suspend fun saveFailed(key: GameKey, at: Instant) = Unit
    }

    private fun detailVm(repo: SqlAchievementRepository, k: GameKey, scope: kotlinx.coroutines.CoroutineScope, art: GameArtRepository? = null, builds: java.util.concurrent.atomic.AtomicInteger) =
        GameDetailViewModel(repo, k, scope, TimeZone.UTC, gamepad = true, artRepo = art, build = { d, o, z, g, a ->
            builds.incrementAndGet()
            buildDetailUi(d, o, z, g, a)
        })

    @Test
    fun settingFocusDoesNotRebuild() = runTest {
        val repo = newRepo()
        val k = key("1")
        repo.seedTwoTabs(k, listOf("a"))
        val builds = java.util.concurrent.atomic.AtomicInteger()
        val vm = detailVm(repo, k, backgroundScope, builds = builds)
        val first = vm.state.await { it != null }
        val before = builds.get()
        vm.setFocused(AchievementKey(k, "b"))
        vm.setFocused(AchievementKey(k, "a"))
        kotlinx.coroutines.delay(100)
        withContext(Dispatchers.Default) { kotlinx.coroutines.delay(300) }
        assertEquals(before, builds.get())
        assertTrue(first === vm.state.value)
        assertEquals(AchievementKey(k, "a"), vm.options.value.focused)
    }

    @Test
    fun focusAndRevealSurviveDataRefresh() = runTest {
        val repo = newRepo()
        val k = key("1")
        repo.seedTwoTabs(k, listOf("a"))
        val builds = java.util.concurrent.atomic.AtomicInteger()
        val vm = detailVm(repo, k, backgroundScope, builds = builds)
        vm.state.await { it != null }
        vm.setFocused(AchievementKey(k, "c"))
        vm.toggleReveal(AchievementKey(k, "d"))
        val before = builds.get()
        repo.seedTwoTabs(k, listOf("a", "b"))
        withContext(Dispatchers.Default.limitedParallelism(1)) { withTimeout(10_000) { while (builds.get() == before) kotlinx.coroutines.delay(20) } }
        assertEquals(AchievementKey(k, "c"), vm.options.value.focused)
        assertEquals(setOf(AchievementKey(k, "d")), vm.options.value.revealed)
    }

    @Test
    fun otherGamesArtDoesNotRebuild() = runTest {
        val repo = newRepo()
        val k = key("1")
        repo.seedTwoTabs(k, listOf("a"))
        val fake = FakeArtRepo()
        val builds = java.util.concurrent.atomic.AtomicInteger()
        val vm = detailVm(repo, k, backgroundScope, fake, builds)
        vm.state.await { it != null }
        val before = builds.get()
        fake.art.value = mapOf(key("2") to GameArt(1, "h", null, null))
        withContext(Dispatchers.Default) { kotlinx.coroutines.delay(300) }
        assertEquals(before, builds.get())
        fake.art.value = mapOf(k to GameArt(2, "mine", null, null))
        assertEquals("mine", vm.state.await { it?.header?.heroUrl != null }!!.header.heroUrl)
    }

    @Test
    fun gameListDebouncesRapidArtBurstsAndEmitsInitialImmediately() = runTest {
        val repo = newRepo()
        val k = key("1")
        repo.saveGameSummary(game(k, "Uno"), null, t1, Progress(1, 4))
        val fakeArt = FakeArtRepo()
        val vm = GameListViewModel(repo, fakeArt, backgroundScope, artDebounce = 80.milliseconds)

        // Primera lectura llega de inmediato sin esperar al debounce.
        val initial = vm.listing.await { it != null }!!
        assertEquals(1, initial.rows.size)
        assertNull(initial.rows.single().coverArtUrl)

        // Ráfaga rápida de arte: al terminar el debounce queda el último valor.
        fakeArt.art.value = mapOf(k to GameArt(1, "h1", null, "p1", "thumb1"))
        fakeArt.art.value = mapOf(k to GameArt(2, "h2", null, "p2", "thumb2"))
        fakeArt.art.value = mapOf(k to GameArt(3, "h3", null, "p3", "thumb3"))

        val updated = vm.rows.await { it.singleOrNull()?.coverArtUrl == "thumb3" }
        assertEquals("thumb3", updated.single().coverArtUrl)
    }
}
