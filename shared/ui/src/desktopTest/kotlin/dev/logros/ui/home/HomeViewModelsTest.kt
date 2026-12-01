package dev.logros.ui.home

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.logros.core.art.GameArt
import dev.logros.core.metrics.Progress
import dev.logros.core.model.Account
import dev.logros.core.model.Achievement
import dev.logros.core.model.AchievementGroup
import dev.logros.core.model.AchievementKey
import dev.logros.core.model.BASE_GROUP_ID
import dev.logros.core.model.Tier
import dev.logros.core.model.Unlock
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.data.art.GameArtRepository
import dev.logros.data.db.LogrosDatabase
import dev.logros.data.repo.SqlAchievementRepository
import dev.logros.data.repo.SyncError
import dev.logros.data.repo.SyncErrorKind
import dev.logros.data.settings.InMemorySettingsStore
import dev.logros.data.settings.UserPreferencesRepository
import dev.logros.ui.profile.ProfileUi
import dev.logros.ui.profile.ProfileViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class HomeViewModelsTest {
    private val t0 = Instant.fromEpochMilliseconds(10_000_000)

    private fun newRepo(): SqlAchievementRepository {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        LogrosDatabase.Schema.create(driver)
        return SqlAchievementRepository(LogrosDatabase(driver))
    }

    private fun account(p: Platform, name: String = "user-${p.name}") = Account(p, "id-${p.name}", name, null, emptyMap())
    private fun game(p: Platform, id: String, title: String) = Game(GameKey(p, id), title, null, null, null, null, null)

    private suspend fun <T> StateFlow<T>.await(cond: (T) -> Boolean): T =
        // Tiempo real: el repositorio usa un dispatcher real y el reloj virtual de runTest saltaría el timeout.
        withContext(Dispatchers.Default.limitedParallelism(1)) { withTimeout(10_000) { first(cond) } }

    /** Reloj falso movible a mano. */
    private class FakeClock(@Volatile var current: Instant) : Clock {
        override fun now(): Instant = current
    }

    @Test
    fun homeReactsToNewGameAndError() = runTest {
        val repo = newRepo()
        repo.upsertAccount(account(Platform.PSN))
        val vm = HomeViewModel(repo, null, backgroundScope, FakeClock(t0), tick = 1.hours)
        val first = vm.state.await { it != null }!!
        assertTrue(first.recent.isEmpty())
        assertTrue(first.alerts.isEmpty())

        repo.saveGameSummary(game(Platform.PSN, "1", "Nuevo"), null, t0, Progress(1, 4))
        assertEquals(listOf("Nuevo"), vm.state.await { it?.recent?.isNotEmpty() == true }!!.recent.map { it.title })

        repo.setSyncError(Platform.PSN, SyncError(SyncErrorKind.NETWORK, null, t0))
        assertEquals(Platform.PSN, vm.state.await { it?.alerts?.isNotEmpty() == true }!!.alerts.single().platform)
    }

    @Test
    fun homeStatusTicksWithClock() = runTest {
        val repo = newRepo()
        repo.upsertAccount(account(Platform.PSN))
        repo.setSyncState(Platform.PSN, t0)
        val clock = FakeClock(t0)
        val vm = HomeViewModel(repo, null, backgroundScope, clock, tick = 20.milliseconds)
        val before = vm.state.await { it != null && it.statusText.contains("sincronizado") }!!.statusText
        clock.current = t0 + 5.minutes
        val after = vm.state.await { it?.statusText != before }!!.statusText
        assertTrue(after.contains("5 min"), after)
    }

    /** L1/R1: el destacado no da la vuelta, y si la lista encoge se sigue desde el último que queda. */
    @Test
    fun featuredStepsWithinTheList() = runTest {
        val repo = newRepo()
        repo.upsertAccount(account(Platform.PSN))
        (1..3).forEach { repo.saveGameSummary(game(Platform.PSN, "$it", "J$it"), null, t0 - it.hours, Progress(1, 4)) }
        val vm = HomeViewModel(repo, null, backgroundScope, FakeClock(t0), tick = 1.hours)
        vm.state.await { it?.featured?.size == 3 }
        assertEquals(0, vm.featuredIndex.value)
        vm.stepFeatured(-1)
        assertEquals(0, vm.featuredIndex.await { it == 0 })
        repeat(5) { vm.stepFeatured(1) }
        assertEquals(2, vm.featuredIndex.await { it == 2 })
        vm.stepFeatured(-1)
        assertEquals(1, vm.featuredIndex.await { it == 1 })
        vm.resetFeatured()
        assertEquals(0, vm.featuredIndex.await { it == 0 })
    }

    /** El destacado es un juego, no una posición: si una sincronización reordena la actividad, no cambia. */
    @Test
    fun featuredFollowsTheGameWhenTheListIsReordered() = runTest {
        val repo = newRepo()
        repo.upsertAccount(account(Platform.PSN))
        (1..3).forEach { repo.saveGameSummary(game(Platform.PSN, "$it", "J$it"), null, t0 - it.hours, Progress(1, 4)) }
        val vm = HomeViewModel(repo, null, backgroundScope, FakeClock(t0), tick = 1.hours)
        vm.state.await { it?.featured?.size == 3 }
        vm.stepFeatured(1)
        assertEquals(1, vm.featuredIndex.await { it == 1 })
        val second = vm.state.value!!.featured[1].key
        // J2 pasa a ser el más reciente: ahora es el primero de la lista y state lo refleja atómicamente.
        repo.saveGameSummary(game(Platform.PSN, "2", "J2"), null, t0 + 1.hours, Progress(2, 4))
        val reordered = vm.state.await { it?.featured?.first()?.key == second }!!
        assertEquals(0, reordered.featuredIndex)
        assertEquals(second, reordered.featuredKey)
        assertEquals(0, vm.featuredIndex.await { it == 0 })
        vm.stepFeatured(1)
        assertEquals(1, vm.featuredIndex.await { it == 1 })
        assertEquals(1, vm.featuredIndex.value)
    }

    /** De punta a punta: un desbloqueo de ayer cae en la última semana de la gráfica. */
    @Test
    fun weeklyActivityCountsYesterdayInTheLastBucket() = runTest {
        val repo = newRepo()
        repo.upsertAccount(account(Platform.PSN))
        // Miércoles 2024-01-10 12:00 UTC: ayer (martes) es de la misma semana.
        val now = Instant.parse("2024-01-10T12:00:00Z")
        val g = game(Platform.PSN, "1", "J1")
        val key = AchievementKey(g.key, "a1")
        repo.saveGameDetail(
            g,
            listOf(AchievementGroup(g.key, BASE_GROUP_ID, "Base", true)),
            listOf(Achievement(key, BASE_GROUP_ID, "a1", "d", null, Tier.GOLD, 10, null, false, 0)),
            listOf(Unlock(key, now - 1.days, null)),
            now, now,
        )
        val vm = HomeViewModel(repo, null, backgroundScope, FakeClock(now), tick = 1.hours, zone = TimeZone.UTC)
        val weekly = vm.state.await { it != null && it.weeklyActivity.sum() > 0 }!!.weeklyActivity
        assertEquals(1, weekly.last())
        assertEquals(1, weekly.sum())
    }

    @Test
    fun profileNullWhenUnlinked() = runTest {
        val repo = newRepo()
        repo.upsertAccount(account(Platform.PSN))
        repo.saveGameSummary(game(Platform.PSN, "1", "Mio"), null, t0, Progress(1, 4))
        val steam = ProfileViewModel(repo, Platform.STEAM, backgroundScope, TimeZone.UTC)
        val psn = ProfileViewModel(repo, Platform.PSN, backgroundScope, TimeZone.UTC)
        assertEquals("user-PSN", psn.state.await { it != null }!!.username)
        // Señal positiva: el VM de PSN ya procesó las escrituras, así que el de Steam también pudo hacerlo.
        assertNull(steam.state.value)

        // Desvincular la plataforma con el perfil abierto: el estado vuelve a null.
        repo.clearPlatform(Platform.PSN)
        assertNull(psn.state.await { it == null })

        // Vincular de nuevo: el flujo sigue vivo.
        repo.upsertAccount(account(Platform.PSN, "otra"))
        assertEquals("otra", psn.state.await { it != null }!!.username)
        assertNull(steam.state.value)
    }

    @Test
    fun profileUpdatesAfterSync() = runTest {
        val repo = newRepo()
        repo.upsertAccount(account(Platform.PSN))
        val vm = ProfileViewModel(repo, Platform.PSN, backgroundScope, TimeZone.UTC)
        assertTrue(vm.state.await { it != null }!!.recent.isEmpty())
        repo.saveGameSummary(game(Platform.PSN, "1", "Mio"), null, t0, Progress(1, 4))
        repo.saveGameSummary(game(Platform.XBOX, "2", "Ajeno"), null, t0, Progress(1, 4))
        val s = vm.state.await { it?.recent?.isNotEmpty() == true }!!
        assertEquals(listOf("Mio"), s.recent.map { it.title })
    }

    private class FakeArt(val map: Map<GameKey, GameArt>) : GameArtRepository {
        override fun observeArt(): Flow<Map<GameKey, GameArt>> = flowOf(map)
        override suspend fun gamesNeedingArt(now: Instant, retryNotFoundAfter: Duration, limit: Int) = emptyList<Game>()
        override suspend fun saveFound(key: GameKey, art: GameArt, at: Instant) = Unit
        override suspend fun saveNotFound(key: GameKey, at: Instant) = Unit
        override suspend fun saveFailed(key: GameKey, at: Instant) = Unit
    }

    @Test
    fun stateIncludesArtAndActivity() = runTest {
        val repo = newRepo()
        repo.upsertAccount(account(Platform.PSN, "Juan"))
        val g = game(Platform.PSN, "1", "Mio")
        repo.saveGameSummary(g, null, t0, Progress(1, 4))
        val art = GameArt(7, "hero", "logo", "portrait", "thumb")
        val vm = HomeViewModel(repo, FakeArt(mapOf(g.key to art)), backgroundScope, FakeClock(t0), tick = 1.hours, zone = TimeZone.UTC)
        val s = vm.state.await { it?.featured?.isNotEmpty() == true }!!
        assertEquals("hero", s.featured.single().heroUrl)
        assertEquals("logo", s.featured.single().logoUrl)
        assertEquals("thumb", s.recent.single().portraitUrl)
        assertEquals("Hola, Juan", s.greeting)
        assertEquals(12, s.weeklyActivity.size)
        assertTrue(s.activity.isEmpty())
    }

    @Test
    fun homeGreetingAndSteamShowcaseReactToUserPreferences() = runTest {
        val repo = newRepo()
        val prefs = UserPreferencesRepository(InMemorySettingsStore())
        repo.upsertAccount(account(Platform.PSN, "JugadorPSN"))
        repo.upsertAccount(account(Platform.STEAM, "JugadorSteam"))
        repo.saveGameSummary(game(Platform.STEAM, "10", "Alfa"), null, t0, Progress(10, 10))
        repo.saveGameSummary(game(Platform.STEAM, "20", "Beta"), null, t0 - 1.hours, Progress(10, 10))

        val homeVm = HomeViewModel(repo, null, backgroundScope, FakeClock(t0), tick = 1.hours, zone = TimeZone.UTC, prefs = prefs)
        val steamVm = ProfileViewModel(repo, Platform.STEAM, backgroundScope, TimeZone.UTC, prefs = prefs)

        assertEquals("Hola, JugadorPSN", homeVm.state.await { it != null }!!.greeting)
        prefs.setPrimaryPlatform(Platform.STEAM)
        assertEquals("Hola, JugadorSteam", homeVm.state.await { it?.greeting == "Hola, JugadorSteam" }!!.greeting)

        val initialShowcase = (steamVm.state.await { it != null } as ProfileUi.Steam).showcase
        assertEquals(listOf("Alfa", "Beta"), initialShowcase.map { it.title })

        prefs.setSteamShowcase(listOf("20", "10"))
        val customShowcase = (steamVm.state.await { (it as? ProfileUi.Steam)?.showcase?.firstOrNull()?.title == "Beta" } as ProfileUi.Steam).showcase
        assertEquals(listOf("Beta", "Alfa"), customShowcase.map { it.title })
    }
}
