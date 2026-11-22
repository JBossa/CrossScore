package dev.logros.data.sync

import dev.logros.core.connector.ConnectorError
import dev.logros.core.connector.GameSummary
import dev.logros.core.connector.PlatformConnector
import dev.logros.core.metrics.Progress
import dev.logros.core.model.Platform
import dev.logros.data.repo.AchievementRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

sealed interface PlatformSyncResult {
    /** [skipped]: juegos cuyo detalle fallo de forma aislada; se reintentan en la siguiente sincronizacion. */
    data class Ok(val gamesUpdated: Int, val skipped: Int = 0) : PlatformSyncResult
    data class Failed(val error: ConnectorError) : PlatformSyncResult
}

data class SyncProgress(val platform: Platform?, val done: Int, val total: Int)

/**
 * Debe existir una sola instancia compartida por proceso (singleton en la DI): las llamadas
 * concurrentes a [syncAll] se serializan con un mutex y comparten [progress].
 */
class SyncEngine(
    private val connectors: suspend () -> List<PlatformConnector>,
    private val repo: AchievementRepository,
    private val clock: Clock = Clock.System,
    private val sleep: suspend (Duration) -> Unit = { delay(it) },
) {
    private val lock = Mutex()
    private val _progress = MutableStateFlow(SyncProgress(null, 0, 0))
    val progress: StateFlow<SyncProgress> = _progress.asStateFlow()

    /** Nunca lanza (salvo cancelación): cada conector se aísla y reporta su resultado. */
    suspend fun syncAll(): Map<Platform, PlatformSyncResult> = lock.withLock { syncAllLocked() }

    private suspend fun syncAllLocked(): Map<Platform, PlatformSyncResult> {
        val results = LinkedHashMap<Platform, PlatformSyncResult>()
        try {
            val list = try {
                connectors()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return results
            }
            for (c in list) {
                results[c.platform] = try {
                    syncOne(c)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ConnectorError) {
                    PlatformSyncResult.Failed(e)
                } catch (e: Exception) {
                    PlatformSyncResult.Failed(ConnectorError.Unexpected(e::class.simpleName ?: "Exception"))
                }
            }
        } finally {
            _progress.value = SyncProgress(null, 0, 0)
        }
        return results
    }

    private suspend fun syncOne(c: PlatformConnector): PlatformSyncResult.Ok {
        val platform = c.platform
        repo.upsertAccount(withRetry { c.fetchProfile() })
        val summaries = withRetry { c.fetchGames() }

        val pending = ArrayList<GameSummary>()
        for (s in summaries) {
            val key = s.game.key
            val prev = repo.storedLastActivity(key)
            val synced = repo.detailSyncedAt(key)
            val counts = counts(s)
            val act = s.lastActivityAt
            // Se compara con lo registrado en el ultimo guardado de DETALLE (R3), no con el ultimo resumen.
            val needsDetail = synced == null ||
                (act != null && (prev == null || act > prev)) ||
                (counts != null && repo.storedDetailCounts(key) != counts)
            repo.saveGameSummary(s.game, s.raAward, s.lastActivityAt, counts)
            if (needsDetail) pending += s
        }

        _progress.value = SyncProgress(platform, 0, pending.size)
        var done = 0
        var updated = 0
        var skipped = 0
        for (s in pending) {
            val key = s.game.key
            try {
                val d = withRetry { c.fetchGameDetail(key) }
                repo.saveGameDetail(
                    d.game, d.groups, d.achievements, d.unlocks, clock.now(), s.lastActivityAt, counts(s),
                )
                updated++
            } catch (e: CancellationException) {
                throw e
            } catch (e: ConnectorError.Unexpected) {
                // Un juego "envenenado" no bloquea la plataforma: se omite y se reintenta la proxima vez
                // (queda sin detail_synced_at o con contadores/actividad viejos).
                skipped++
            } catch (e: ConnectorError) {
                // Unauthorized, Network o RateLimited agotado: el problema no es de este juego.
                throw e
            } catch (e: Exception) {
                skipped++
            }
            done++
            _progress.value = SyncProgress(platform, done, pending.size)
        }
        repo.setSyncState(platform, clock.now())
        return PlatformSyncResult.Ok(updated, skipped)
    }

    private fun counts(s: GameSummary): Progress? {
        val earned = s.earned
        val total = s.total
        return if (earned != null && total != null) Progress(earned, total) else null
    }

    private suspend fun <T> withRetry(block: suspend () -> T): T {
        var attempt = 1
        while (true) {
            try {
                return block()
            } catch (e: ConnectorError.RateLimited) {
                if (attempt > MAX_RETRIES) throw e
                val wait = e.retryAfterSeconds?.seconds ?: (1L shl attempt).seconds
                sleep(wait)
                attempt++
            }
        }
    }

    private companion object {
        const val MAX_RETRIES = 3
    }
}
