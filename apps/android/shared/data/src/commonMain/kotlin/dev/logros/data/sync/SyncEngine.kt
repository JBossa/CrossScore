package dev.logros.data.sync

import dev.logros.core.art.ArtSource
import dev.logros.core.connector.ConnectorError
import dev.logros.core.connector.GameSummary
import dev.logros.core.connector.PlatformConnector
import dev.logros.core.metrics.Progress
import dev.logros.core.metrics.isCompleted
import dev.logros.core.metrics.meanCompletion
import dev.logros.core.model.Account
import dev.logros.core.model.Platform
import dev.logros.data.art.ArtStatus
import dev.logros.data.art.ART_RETRY_FAILED
import dev.logros.data.art.ART_RETRY_NOT_FOUND
import dev.logros.data.art.GameArtRepository
import dev.logros.data.repo.AchievementRepository
import dev.logros.data.repo.GameSummaryRow
import dev.logros.data.repo.ProfileSnapshot
import dev.logros.data.repo.SyncError
import dev.logros.data.repo.SyncErrorKind
import dev.logros.data.settings.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

sealed interface PlatformSyncResult {
    /** [skipped]: juegos cuyo detalle fallo de forma aislada; se reintentan en la siguiente sincronizacion. */
    data class Ok(val gamesUpdated: Int, val skipped: Int = 0) : PlatformSyncResult
    data class Failed(val error: ConnectorError) : PlatformSyncResult

    /**
     * Detenida por [SyncEngine.runExclusive] (vincular o desvincular una cuenta): no es un fallo, no guarda
     * estado ni error y se completa en la siguiente sincronización. También la reciben las plataformas que
     * aún no habían empezado.
     */
    data object Stopped : PlatformSyncResult
}

data class SyncProgress(val platform: Platform?, val done: Int, val total: Int)

enum class SyncPhase {
    PENDING,
    PROFILE,
    GAMES,
    DETAILS,
    DONE,
    FAILED,
    STOPPED,
}

data class PlatformRunProgress(
    val platform: Platform,
    val phase: SyncPhase,
    val done: Int = 0,
    val total: Int = 0,
    val gamesUpdated: Int = 0,
    val skipped: Int = 0,
    val error: ConnectorError? = null,
)

data class ArtRunProgress(
    val active: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
)

data class SyncRunSnapshot(
    val running: Boolean = false,
    val activePlatform: Platform? = null,
    val platforms: Map<Platform, PlatformRunProgress> = emptyMap(),
    val art: ArtRunProgress = ArtRunProgress(),
)

/**
 * Debe existir una sola instancia compartida por proceso (singleton en la DI): las llamadas
 * concurrentes a [syncAll] se serializan con un mutex y comparten [progress].
 */
class SyncEngine(
    private val connectors: suspend () -> List<PlatformConnector>,
    private val repo: AchievementRepository,
    private val clock: Clock = Clock.System,
    private val artSource: suspend () -> ArtSource? = { null },
    private val artRepo: GameArtRepository? = null,
    private val settings: SettingsStore? = null,
    private val sleep: suspend (Duration) -> Unit = { delay(it) },
) {
    private val lock = Mutex()
    private val _progress = MutableStateFlow(SyncProgress(null, 0, 0))
    val progress: StateFlow<SyncProgress> = _progress.asStateFlow()
    private val _runSnapshot = MutableStateFlow(SyncRunSnapshot())
    val runSnapshot: StateFlow<SyncRunSnapshot> = _runSnapshot.asStateFlow()
    private val _isSyncing = MutableStateFlow(false)

    /** `true` desde que se toma el mutex hasta que termina [syncAll] (worker, ciclo de escritorio y manual). */
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    /** Peticiones de [runExclusive] pendientes o en curso; mientras haya alguna, la sincronización se detiene. */
    private val exclusiveRequests = MutableStateFlow(0)

    /**
     * Ejecuta [block] sin ninguna sincronización en curso (mismo mutex que [syncAll]). Si hay una, le pide
     * que se detenga: lo comprueba entre juegos, entre plataformas y antes y después de cada espera de
     * reintento, así que la espera máxima es una petición en curso. La plataforma detenida no escribe nada
     * más y se reporta como [PlatformSyncResult.Stopped]. Lo usan vincular y desvincular para que una
     * sincronización con credenciales viejas no mezcle ni resucite datos tras borrar la plataforma.
     */
    suspend fun <T> runExclusive(block: suspend () -> T): T {
        exclusiveRequests.update { it + 1 }
        try {
            return lock.withLock { block() }
        } finally {
            exclusiveRequests.update { it - 1 }
        }
    }

    private fun stopRequested(): Boolean = exclusiveRequests.value > 0

    private fun checkStop() {
        if (stopRequested()) throw SyncStopped()
    }

    /** Interna: corta la plataforma en curso sin tratarse como fallo. */
    private class SyncStopped : Exception()

    /** Nunca lanza (salvo cancelación): cada conector se aísla y reporta su resultado. */
    suspend fun syncAll(): Map<Platform, PlatformSyncResult> = lock.withLock {
        _isSyncing.value = true
        try {
            syncAllLocked()
        } finally {
            _isSyncing.value = false
        }
    }

    /**
     * Descarga solo el arte pendiente de SteamGridDB sin volver a sincronizar las plataformas.
     * Por defecto procesa toda la biblioteca pendiente (en lugar del lote de 40 de [syncAll]).
     */
    suspend fun syncArtOnly(limit: Int = Int.MAX_VALUE) = lock.withLock {
        _isSyncing.value = true
        _runSnapshot.update { it.copy(running = true, activePlatform = null, art = ArtRunProgress()) }
        try {
            syncArtSafely(limit)
        } finally {
            _progress.value = SyncProgress(null, 0, 0)
            _runSnapshot.update { it.copy(running = false, activePlatform = null, art = it.art.copy(active = false)) }
            _isSyncing.value = false
        }
    }

    private fun updatePlatformRun(
        platform: Platform,
        active: Boolean = true,
        transform: (PlatformRunProgress) -> PlatformRunProgress,
    ) {
        _runSnapshot.update { snap ->
            val current = snap.platforms[platform] ?: PlatformRunProgress(platform, SyncPhase.PENDING)
            val nextPlatforms = LinkedHashMap<Platform, PlatformRunProgress>(snap.platforms.size + 1)
            nextPlatforms.putAll(snap.platforms)
            nextPlatforms[platform] = transform(current)
            snap.copy(
                activePlatform = if (active) platform else snap.activePlatform,
                platforms = nextPlatforms,
            )
        }
    }

    private suspend fun syncAllLocked(): Map<Platform, PlatformSyncResult> {
        val results = LinkedHashMap<Platform, PlatformSyncResult>()
        _runSnapshot.update { it.copy(running = true, activePlatform = null, art = ArtRunProgress()) }
        try {
            val list = try {
                connectors()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return results
            }
            val initialPlatforms = LinkedHashMap<Platform, PlatformRunProgress>(list.size)
            for (c in list) {
                initialPlatforms[c.platform] = PlatformRunProgress(c.platform, SyncPhase.PENDING)
            }
            _runSnapshot.value = SyncRunSnapshot(
                running = true,
                activePlatform = null,
                platforms = initialPlatforms,
                art = ArtRunProgress(),
            )
            for (c in list) {
                if (stopRequested()) {
                    results[c.platform] = PlatformSyncResult.Stopped
                    updatePlatformRun(c.platform, active = false) { it.copy(phase = SyncPhase.STOPPED, error = null) }
                    continue
                }
                _runSnapshot.update { it.copy(activePlatform = c.platform) }
                val result = try {
                    syncOne(c)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: SyncStopped) {
                    // No se guarda nada más de esta plataforma (ni estado ni error).
                    results[c.platform] = PlatformSyncResult.Stopped
                    updatePlatformRun(c.platform, active = false) { it.copy(phase = SyncPhase.STOPPED, error = null) }
                    continue
                } catch (e: ConnectorError) {
                    PlatformSyncResult.Failed(e)
                } catch (e: Exception) {
                    PlatformSyncResult.Failed(ConnectorError.Unexpected(e::class.simpleName ?: "Exception"))
                }
                if (result is PlatformSyncResult.Failed && stopRequested()) {
                    // Falló mientras se cambiaba la cuenta: no se guarda un error de la cuenta vieja.
                    results[c.platform] = PlatformSyncResult.Stopped
                    updatePlatformRun(c.platform, active = false) { it.copy(phase = SyncPhase.STOPPED, error = null) }
                    continue
                }
                results[c.platform] = result
                when (result) {
                    is PlatformSyncResult.Ok -> updatePlatformRun(c.platform, active = false) {
                        it.copy(
                            phase = SyncPhase.DONE,
                            gamesUpdated = result.gamesUpdated,
                            skipped = result.skipped,
                            error = null,
                        )
                    }
                    is PlatformSyncResult.Failed -> updatePlatformRun(c.platform, active = false) {
                        it.copy(phase = SyncPhase.FAILED, error = result.error)
                    }
                    PlatformSyncResult.Stopped -> updatePlatformRun(c.platform, active = false) {
                        it.copy(phase = SyncPhase.STOPPED, error = null)
                    }
                }
                try {
                    persistOutcome(c.platform, result)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Un fallo al persistir el estado no debe detener a las demas plataformas.
                }
            }
            _runSnapshot.update { it.copy(activePlatform = null) }
            syncArtSafely()
        } finally {
            _progress.value = SyncProgress(null, 0, 0)
            _runSnapshot.update { it.copy(running = false, activePlatform = null, art = it.art.copy(active = false)) }
        }
        return results
    }

    /** La fase de arte nunca afecta a los resultados de las plataformas: solo la cancelación se propaga. */
    private suspend fun syncArtSafely(limit: Int = ART_LIMIT) {
        try {
            syncArt(limit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Parada (SyncStopped), Network, RateLimited o cualquier otro fallo que escape de syncArt: se termina la
            // fase; los juegos pendientes se reintentan en la siguiente sincronizacion.
        }
    }

    /**
     * Busca el arte de los juegos pendientes, en serie. Un fallo inesperado de un juego (Unexpected o cualquier otra
     * excepción de la fuente) lo marca como fallido (se reintenta a los [ART_RETRY_FAILED], 1 día) y se sigue con el siguiente:
     * un juego «envenenado» no bloquea a los demás. [ART_MAX_FAILURES_IN_A_ROW] fallos seguidos indican que falla
     * SteamGridDB, no el juego: se corta la fase sin marcar el último. Network y RateLimited cortan la fase sin
     * marcar nada; Unauthorized la corta y guarda [ArtStatus.INVALID_KEY].
     */
    private suspend fun syncArt(limit: Int = ART_LIMIT) {
        val repo = artRepo ?: return
        if (stopRequested()) return
        val source = artSource() ?: return
        val games = repo.gamesNeedingArt(clock.now(), ART_RETRY_NOT_FOUND, limit)
        var anyOk = false
        var invalidKey = false
        var failuresInARow = 0
        try {
            _progress.value = SyncProgress(null, 0, games.size)
            _runSnapshot.update { it.copy(art = ArtRunProgress(active = true, done = 0, total = games.size)) }
            for ((index, game) in games.withIndex()) {
                checkStop()
                val found = try {
                    source.find(game)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ConnectorError.Unauthorized) {
                    throw e
                } catch (e: ConnectorError.Network) {
                    throw e
                } catch (e: ConnectorError.RateLimited) {
                    throw e
                } catch (e: Exception) {
                    if (++failuresInARow >= ART_MAX_FAILURES_IN_A_ROW) break
                    repo.saveFailed(game.key, clock.now())
                    _progress.value = SyncProgress(null, index + 1, games.size)
                    _runSnapshot.update { it.copy(art = ArtRunProgress(active = true, done = index + 1, total = games.size)) }
                    sleep(ART_PACING)
                    continue
                }
                failuresInARow = 0
                val now = clock.now()
                if (found != null) repo.saveFound(game.key, found, now) else repo.saveNotFound(game.key, now)
                anyOk = true
                _progress.value = SyncProgress(null, index + 1, games.size)
                _runSnapshot.update { it.copy(art = ArtRunProgress(active = true, done = index + 1, total = games.size)) }
                sleep(ART_PACING)
            }
        } catch (e: ConnectorError.Unauthorized) {
            invalidKey = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Parada, Network, RateLimited u otro fallo (p. ej. al guardar): termina la fase sin marcar los juegos
            // pendientes (se reintentan en la siguiente sincronizacion).
        } finally {
            _runSnapshot.update { it.copy(art = it.art.copy(active = false)) }
        }
        when {
            invalidKey -> settings?.put(ArtStatus.SETTING_KEY, ArtStatus.INVALID_KEY.name)
            anyOk -> settings?.put(ArtStatus.SETTING_KEY, ArtStatus.OK.name)
        }
    }

    private suspend fun persistOutcome(platform: Platform, result: PlatformSyncResult) {
        when (result) {
            is PlatformSyncResult.Ok -> repo.clearSyncError(platform)
            PlatformSyncResult.Stopped -> Unit // nunca se persiste
            is PlatformSyncResult.Failed -> {
                val e = result.error
                val (kind, message) = when (e) {
                    is ConnectorError.Unauthorized -> SyncErrorKind.UNAUTHORIZED to e.message
                    is ConnectorError.Network -> SyncErrorKind.NETWORK to null
                    is ConnectorError.RateLimited -> SyncErrorKind.RATE_LIMITED to null
                    else -> SyncErrorKind.UNEXPECTED to null
                }
                repo.setSyncError(platform, SyncError(kind, message, clock.now()))
            }
        }
    }

    private suspend fun syncOne(c: PlatformConnector): PlatformSyncResult.Ok {
        val platform = c.platform
        updatePlatformRun(platform) { it.copy(phase = SyncPhase.PROFILE) }
        val profile = withRetry { c.fetchProfile() }
        checkStop()
        repo.upsertAccount(profile)
        updatePlatformRun(platform) { it.copy(phase = SyncPhase.GAMES) }
        val summaries = withRetry { c.fetchGames() }
        checkStop()

        val states = repo.detailStates(platform)
        val pending = ArrayList<GameSummary>()
        val rows = ArrayList<GameSummaryRow>(summaries.size)
        for (s in summaries) {
            val state = states[s.game.key]
            val counts = counts(s)
            val act = s.lastActivityAt
            // Se compara con lo registrado en el ultimo guardado de DETALLE (R3), no con el ultimo resumen.
            // Con total desconocido (Xbox, R7) basta un cambio de earned para pedir el detalle.
            val needsDetail = state?.syncedAt == null ||
                (act != null && (state.activityAt == null || act > state.activityAt)) ||
                (counts != null && state.counts != counts) ||
                (s.earned != null && s.total == null && s.earned != state.earned)
            rows += GameSummaryRow(s.game, s.raAward, act, counts)
            if (needsDetail) pending += s
        }
        repo.saveGameSummaries(rows)

        _progress.value = SyncProgress(platform, 0, pending.size)
        updatePlatformRun(platform) {
            it.copy(phase = SyncPhase.DETAILS, done = 0, total = pending.size, gamesUpdated = 0, skipped = 0)
        }
        var done = 0
        var updated = 0
        var skipped = 0
        for ((index, s) in pending.withIndex()) {
            val key = s.game.key
            checkStop()
            if (index > 0 && c.detailPacing > Duration.ZERO) {
                sleep(c.detailPacing)
                checkStop()
            }
            try {
                val d = withRetry { c.fetchGameDetail(key) }
                repo.saveGameDetail(
                    d.game, d.groups, d.achievements, d.unlocks, clock.now(), s.lastActivityAt, counts(s), s.earned,
                )
                updated++
            } catch (e: CancellationException) {
                throw e
            } catch (e: SyncStopped) {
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
            updatePlatformRun(platform) {
                it.copy(phase = SyncPhase.DETAILS, done = done, total = pending.size, gamesUpdated = updated, skipped = skipped)
            }
        }
        checkStop()
        val syncedAt = clock.now()
        repo.setSyncState(platform, syncedAt)
        recordProfileSnapshotSafely(profile, syncedAt)
        return PlatformSyncResult.Ok(updated, skipped)
    }

    private suspend fun recordProfileSnapshotSafely(profile: Account, at: kotlin.time.Instant) {
        try {
            val games = repo.observeGameList().first().filter { it.game.key.platform == profile.platform }
            val nativeLevel = when (profile.platform) {
                Platform.PSN, Platform.STEAM -> profile.nativeStats["level"]?.toIntOrNull()
                Platform.RETROACHIEVEMENTS, Platform.XBOX -> null
            }
            val nativePoints = when (profile.platform) {
                Platform.PSN -> null
                Platform.STEAM -> profile.nativeStats["xp"]?.toIntOrNull()
                Platform.RETROACHIEVEMENTS -> profile.nativeStats["TotalPoints"]?.toIntOrNull()
                Platform.XBOX -> profile.nativeStats["gamerscore"]?.toIntOrNull()
            }
            repo.saveProfileSnapshotIfChanged(
                ProfileSnapshot(
                    platform = profile.platform,
                    at = at,
                    gamesCount = games.size,
                    completedCount = games.count { isCompleted(it.base, it.platinumAt != null, it.raAward?.kind) },
                    unlocksCount = games.sumOf { it.base.earned + it.dlc.earned },
                    meanCompletion = meanCompletion(games.map { it.base }),
                    nativeLevel = nativeLevel,
                    nativePoints = nativePoints,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Registrar la instantánea no debe invalidar una sincronización exitosa.
        }
    }

    private fun counts(s: GameSummary): Progress? {
        val earned = s.earned
        val total = s.total
        return if (earned != null && total != null) Progress(earned, total) else null
    }

    /**
     * RateLimited: hasta [MAX_RETRIES] reintentos respetando Retry-After (tope [MAX_WAIT]) o 2 s, 4 s, 8 s.
     * Network: hasta [NETWORK_RETRIES] reintentos tras 2 s y 4 s, para que un timeout suelto no corte una
     * sincronización larga. Cada tipo lleva su propia cuenta.
     */
    private suspend fun <T> withRetry(block: suspend () -> T): T {
        var attempt = 1
        var networkAttempt = 1
        while (true) {
            try {
                return block()
            } catch (e: ConnectorError.RateLimited) {
                if (attempt > MAX_RETRIES) throw e
                val wait = e.retryAfterSeconds?.seconds ?: (1L shl attempt).seconds
                checkStop()
                sleep(minOf(wait, MAX_WAIT))
                checkStop()
                attempt++
            } catch (e: ConnectorError.Network) {
                if (networkAttempt > NETWORK_RETRIES) throw e
                checkStop()
                sleep((1L shl networkAttempt).seconds)
                checkStop()
                networkAttempt++
            }
        }
    }

    private companion object {
        const val MAX_RETRIES = 3
        const val NETWORK_RETRIES = 2
        val MAX_WAIT = 60.seconds
        const val ART_LIMIT = 40
        val ART_PACING = 250.milliseconds
        const val ART_MAX_FAILURES_IN_A_ROW = 3
    }
}
