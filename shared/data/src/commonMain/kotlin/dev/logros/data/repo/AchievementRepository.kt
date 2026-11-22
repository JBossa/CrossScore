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

    /** Guarda solo el resumen del juego; no borra el detalle ya sincronizado. */
    suspend fun saveGameSummary(game: Game, raAward: RaGameAward?, lastActivityAt: Instant?)

    /** Reemplaza grupos, logros y desbloqueos del juego en una sola transaccion. */
    suspend fun saveGameDetail(
        game: GameKey,
        groups: List<AchievementGroup>,
        achievements: List<Achievement>,
        unlocks: List<Unlock>,
        syncedAt: Instant,
        activityAt: Instant?,
    )

    suspend fun detailSyncedAt(game: GameKey): Instant?

    /** Actividad registrada en el ultimo guardado de detalle (no la del resumen). */
    suspend fun storedLastActivity(game: GameKey): Instant?

    fun observeAccounts(): Flow<List<Account>>

    /** Orden: lastActivityAt descendente. */
    fun observeGames(platform: Platform?, limit: Int? = null): Flow<List<GameWithProgress>>

    suspend fun syncState(p: Platform): Instant?
    suspend fun setSyncState(p: Platform, lastSuccessAt: Instant)
}
