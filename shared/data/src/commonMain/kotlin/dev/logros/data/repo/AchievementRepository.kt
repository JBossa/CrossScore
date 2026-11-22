package dev.logros.data.repo

import dev.logros.core.metrics.Progress
import dev.logros.core.model.Account
import dev.logros.core.model.Achievement
import dev.logros.core.model.AchievementGroup
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.RaGameAward
import dev.logros.core.model.Unlock
import kotlinx.coroutines.flow.Flow
import kotlin.time.Instant

data class GameWithProgress(
    val game: Game,
    val base: Progress,
    val platinumEarned: Boolean,
    val raAward: RaGameAward?,
    val lastActivityAt: Instant?,
)

interface AchievementRepository {
    suspend fun upsertAccount(a: Account)

    /**
     * Guarda solo el resumen del juego; no borra el detalle ya sincronizado. Los metadatos nulos
     * no borran valores conocidos. [raAward] nulo elimina el premio guardado. [counts] son los
     * contadores del resumen (se muestran mientras no haya detalle).
     */
    suspend fun saveGameSummary(game: Game, raAward: RaGameAward?, lastActivityAt: Instant?, counts: Progress? = null)

    /**
     * Reemplaza grupos, logros y desbloqueos del juego en una sola transaccion, actualiza sus
     * metadatos (sin borrar valores conocidos con nulos) y crea la fila del juego si no existe.
     * [activityAt] y [summaryCounts] son los del resumen que motivo esta descarga.
     */
    suspend fun saveGameDetail(
        game: Game,
        groups: List<AchievementGroup>,
        achievements: List<Achievement>,
        unlocks: List<Unlock>,
        syncedAt: Instant,
        activityAt: Instant?,
        summaryCounts: Progress? = null,
    )

    suspend fun detailSyncedAt(game: GameKey): Instant?

    /** Actividad registrada en el ultimo guardado de detalle (no la del resumen). */
    suspend fun storedLastActivity(game: GameKey): Instant?

    /** Contadores del resumen registrados en el ultimo guardado de detalle (no los del ultimo resumen). */
    suspend fun storedDetailCounts(game: GameKey): Progress?

    fun observeAccounts(): Flow<List<Account>>

    /** Orden: lastActivityAt descendente. */
    fun observeGames(platform: Platform?, limit: Int? = null): Flow<List<GameWithProgress>>

    suspend fun syncState(p: Platform): Instant?
    suspend fun setSyncState(p: Platform, lastSuccessAt: Instant)
}
