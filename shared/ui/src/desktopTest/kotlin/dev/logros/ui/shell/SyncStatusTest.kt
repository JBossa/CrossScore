package dev.logros.ui.shell

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.logros.core.connector.GameDetail
import dev.logros.core.connector.GameSummary
import dev.logros.core.connector.PlatformConnector
import dev.logros.core.model.Account
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.data.db.LogrosDatabase
import dev.logros.data.repo.SqlAchievementRepository
import dev.logros.data.sync.SyncEngine
import dev.logros.ui.sync.SyncController
import dev.logros.ui.sync.SyncNotice
import dev.logros.core.connector.ConnectorError
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

class SyncStatusTest {
    private class FakeConnector : PlatformConnector {
        override val platform = Platform.PSN
        var gate: CompletableDeferred<Unit>? = null
        var gamesCalls = 0
        var failWith: Exception? = null
        private val game = Game(GameKey(Platform.PSN, "1"), "Juego 1", null, null, null, null, null)

        override suspend fun fetchProfile() = Account(platform, "u", "user", null, emptyMap())
        override suspend fun fetchGames(): List<GameSummary> {
            gamesCalls++
            gate?.await()
            failWith?.let { throw it }
            return listOf(GameSummary(game, 0, 0, Instant.fromEpochMilliseconds(5_000_000), null))
        }
        override suspend fun fetchGameDetail(game: GameKey) = GameDetail(this.game, emptyList(), emptyList(), emptyList())
    }

    private fun newEngine(connector: FakeConnector): Pair<SyncEngine, SqlAchievementRepository> {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        LogrosDatabase.Schema.create(driver)
        val repo = SqlAchievementRepository(LogrosDatabase(driver))
        return SyncEngine({ listOf(connector) }, repo) to repo
    }

    private fun setup(connector: FakeConnector, scope: CoroutineScope): SyncController {
        val (engine, repo) = newEngine(connector)
        return SyncController(engine, repo, scope)
    }

    private suspend fun SyncController.awaitStatus(expected: String?) =
        withTimeout(10_000) { while (status.value?.text != expected) delay(20) }

    @Test
    fun syncNowLeavesConfirmationStatus() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val c = setup(FakeConnector(), scope)
        c.syncNow()
        c.awaitStatus("Sincronizado: 1 juego")
        assertEquals(SyncNotice("Sincronizado: 1 juego"), c.status.value)
        scope.cancel()
    }

    /** La confirmación caduca en la barra superior; un error no (se marca como tal). */
    @Test
    fun failedSyncLeavesErrorNotice() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val c = setup(FakeConnector().apply { failWith = ConnectorError.Unauthorized("Sesión caducada") }, scope)
        c.syncNow()
        c.awaitStatus("Sesión caducada")
        assertEquals(SyncNotice("Sesión caducada", isError = true), c.status.value)
        scope.cancel()
    }

    @Test
    fun twoSyncNowRunOnlyOneSync() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val connector = FakeConnector().apply { gate = CompletableDeferred() }
        val c = setup(connector, scope)
        c.syncNow()
        c.syncNow()
        withTimeout(10_000) { while (connector.gamesCalls == 0) delay(20) }
        delay(200)
        assertEquals(1, connector.gamesCalls)
        assertEquals("Sincronizando…", c.status.first { it != null }?.text)
        connector.gate!!.complete(Unit)
        c.awaitStatus("Sincronizado: 1 juego")
        assertEquals(1, connector.gamesCalls)
        scope.cancel()
    }

    /** Y mientras corre la sincronización del botón de Cuentas (u otra tras vincular): no se encola otra. */
    @Test
    fun syncNowWhileEngineAlreadySyncingDoesNotQueueAnother() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val connector = FakeConnector().apply { gate = CompletableDeferred() }
        val (engine, repo) = newEngine(connector)
        val c = SyncController(engine, repo, scope)
        val other = scope.launch { engine.syncAll() }
        withTimeout(10_000) { while (connector.gamesCalls == 0) delay(20) }
        c.syncNow()
        connector.gate!!.complete(Unit)
        other.join()
        withTimeout(10_000) { while (engine.isSyncing.value) delay(20) }
        delay(500)
        assertEquals(1, connector.gamesCalls)
        scope.cancel()
    }
}
