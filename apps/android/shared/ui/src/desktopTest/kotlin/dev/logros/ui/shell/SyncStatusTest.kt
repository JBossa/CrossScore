package dev.logros.ui.shell

import dev.logros.core.connector.ConnectorError
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.rust.testing.openTestCore
import dev.logros.data.repo.AchievementRepository
import dev.logros.data.sync.PlatformSyncResult
import dev.logros.ui.sync.SyncController
import dev.logros.ui.sync.SyncNotice
import dev.logros.ui.testing.FakeSyncEngine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class SyncStatusTest {
    private val game = Game(GameKey(Platform.PSN, "1"), "Juego 1", null, null, null, null, null)

    private fun fakeEngine(
        repo: AchievementRepository,
        calls: AtomicInteger = AtomicInteger(),
        gate: CompletableDeferred<Unit>? = null,
        failWith: ConnectorError? = null,
    ): FakeSyncEngine = FakeSyncEngine(
        onSyncAll = {
            calls.incrementAndGet()
            gate?.await()
            if (failWith != null) {
                mapOf(Platform.PSN to PlatformSyncResult.Failed(failWith))
            } else {
                repo.saveGameSummary(game, null, Instant.fromEpochMilliseconds(5_000_000))
                mapOf(Platform.PSN to PlatformSyncResult.Ok(1))
            }
        },
    )

    private suspend fun SyncController.awaitStatus(expected: String?) =
        withTimeout(10_000) { while (status.value?.text != expected) delay(20) }

    @Test
    fun syncNowLeavesConfirmationStatus() = openTestCore().use { core ->
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val engine = fakeEngine(core.achievements)
                val c = SyncController(engine, core.achievements, scope)
                c.syncNow()
                c.awaitStatus("Sincronizado: 1 juego")
                assertEquals(SyncNotice("Sincronizado: 1 juego"), c.status.value)
            } finally {
                scope.coroutineContext.job.cancelAndJoin()
            }
        }
    }

    /** La confirmación caduca en la barra lateral; un error no (se marca como tal). */
    @Test
    fun failedSyncLeavesErrorNotice() = openTestCore().use { core ->
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val engine = fakeEngine(core.achievements, failWith = ConnectorError.Unauthorized("Sesión caducada"))
                val c = SyncController(engine, core.achievements, scope)
                c.syncNow()
                c.awaitStatus("Sesión caducada")
                assertEquals(SyncNotice("Sesión caducada", isError = true), c.status.value)
            } finally {
                scope.coroutineContext.job.cancelAndJoin()
            }
        }
    }

    @Test
    fun syncNow_shows_error_notice_when_sync_reports_failure() = openTestCore().use { core ->
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val engine = fakeEngine(
                    core.achievements,
                    failWith = ConnectorError.Unexpected("Error inesperado"),
                )
                val c = SyncController(engine, core.achievements, scope)
                c.syncNow()
                withTimeout(10_000) { c.busy.first { !it } }
                val notice = assertNotNull(c.status.value)
                assertTrue(notice.isError)
                assertEquals("Error al sincronizar", notice.text)
                assertFalse(c.busy.value)
            } finally {
                scope.coroutineContext.job.cancelAndJoin()
            }
        }
    }

    @Test
    fun twoSyncNowRunOnlyOneSync() = openTestCore().use { core ->
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val gate = CompletableDeferred<Unit>()
            val calls = AtomicInteger()
            try {
                val engine = fakeEngine(core.achievements, calls = calls, gate = gate)
                val c = SyncController(engine, core.achievements, scope)
                c.syncNow()
                c.syncNow()
                withTimeout(10_000) { while (calls.get() == 0) delay(20) }
                delay(200)
                assertEquals(1, calls.get())
                assertEquals("Sincronizando…", c.status.first { it != null }?.text)
                gate.complete(Unit)
                c.awaitStatus("Sincronizado: 1 juego")
                assertEquals(1, calls.get())
            } finally {
                gate.complete(Unit)
                scope.coroutineContext.job.cancelAndJoin()
            }
        }
    }

    /** Y mientras corre la sincronización del botón de Cuentas (u otra tras vincular): no se encola otra. */
    @Test
    fun syncNowWhileEngineAlreadySyncingDoesNotQueueAnother() = openTestCore().use { core ->
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val gate = CompletableDeferred<Unit>()
            val calls = AtomicInteger()
            try {
                val engine = fakeEngine(core.achievements, calls = calls, gate = gate)
                val c = SyncController(engine, core.achievements, scope)
                val other = scope.launch { engine.syncAll() }
                withTimeout(10_000) { while (calls.get() == 0) delay(20) }
                c.syncNow()
                gate.complete(Unit)
                other.join()
                withTimeout(10_000) { while (engine.isSyncing.value) delay(20) }
                delay(500)
                assertEquals(1, calls.get())
            } finally {
                gate.complete(Unit)
                scope.coroutineContext.job.cancelAndJoin()
            }
        }
    }
}
