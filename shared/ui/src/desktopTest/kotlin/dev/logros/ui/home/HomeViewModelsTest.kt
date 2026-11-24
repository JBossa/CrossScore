package dev.logros.ui.home

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.logros.core.metrics.Progress
import dev.logros.core.model.Account
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.data.db.LogrosDatabase
import dev.logros.data.repo.SqlAchievementRepository
import dev.logros.data.repo.SyncError
import dev.logros.data.repo.SyncErrorKind
import dev.logros.ui.profile.ProfileViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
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
        val vm = HomeViewModel(repo, backgroundScope, FakeClock(t0), tick = 1.hours)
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
        val vm = HomeViewModel(repo, backgroundScope, clock, tick = 20.milliseconds)
        val before = vm.state.await { it != null && it.statusText.contains("sincronizado") }!!.statusText
        clock.current = t0 + 5.minutes
        val after = vm.state.await { it?.statusText != before }!!.statusText
        assertTrue(after.contains("5 min"), after)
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
}
