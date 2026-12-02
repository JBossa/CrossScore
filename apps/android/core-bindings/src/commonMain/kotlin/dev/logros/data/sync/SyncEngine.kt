package dev.logros.data.sync

import dev.logros.core.connector.ConnectorError
import dev.logros.core.model.Platform
import kotlinx.coroutines.flow.StateFlow

sealed interface PlatformSyncResult {
    /** [skipped]: juegos cuyo detalle falló de forma aislada; se reintentan en la siguiente sincronización. */
    data class Ok(val gamesUpdated: Int, val skipped: Int = 0) : PlatformSyncResult
    data class Failed(val error: ConnectorError) : PlatformSyncResult

    /**
     * Detenida por una vinculación o desvinculación en curso: no es un fallo, no guarda
     * estado ni error y se completa en la siguiente sincronización.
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
 * Motor de sincronización expuesto a la interfaz; la implementación delega en el core en Rust.
 *
 * Contrato de errores: ni [syncAll] ni [syncArtOnly] lanzan excepciones salvo
 * [kotlinx.coroutines.CancellationException].
 */
interface SyncEngine {
    val isSyncing: StateFlow<Boolean>
    val progress: StateFlow<SyncProgress>
    val runSnapshot: StateFlow<SyncRunSnapshot>

    /**
     * Sincroniza todas las cuentas vinculadas. No lanza salvo [kotlinx.coroutines.CancellationException]:
     * cualquier otro fallo se devuelve como [PlatformSyncResult.Failed] para cada plataforma vinculada
     * (o un mapa vacío si tampoco es posible leer las cuentas).
     */
    suspend fun syncAll(): Map<Platform, PlatformSyncResult>

    /**
     * Descarga solo el arte pendiente sin volver a consultar las plataformas. No lanza salvo
     * [kotlinx.coroutines.CancellationException].
     */
    suspend fun syncArtOnly(limit: Int = Int.MAX_VALUE)
}
