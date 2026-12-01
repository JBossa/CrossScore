package dev.logros.data.repo

import dev.logros.core.metrics.Progress
import dev.logros.core.model.Account
import dev.logros.core.model.Achievement
import dev.logros.core.model.AchievementGroup
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.AchievementKey
import dev.logros.core.model.Platform
import dev.logros.core.model.Tier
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

/** Fila de la lista de juegos. */
data class GameListEntry(
    val game: Game,
    val hasDetail: Boolean,
    /** Como [GameWithProgress]: el resumen si no hay detalle. */
    val base: Progress,
    /** Suma de los grupos no base; Progress(0, 0) si no hay. */
    val dlc: Progress,
    val dlcGroups: Int,
    /** Ganados por tipo en el grupo base; solo tipos con más de 0. */
    val earnedByTier: Map<Tier, Int>,
    /** Puntos ganados / totales del grupo base; null si ningún logro base tiene points. */
    val points: Progress?,
    val platinumAt: Instant?,
    /** Desbloqueo más antiguo con fecha conocida, de cualquier grupo. */
    val firstUnlockAt: Instant?,
    /** Desbloqueo más reciente con fecha conocida del grupo base. */
    val lastBaseUnlockAt: Instant?,
    val raAward: RaGameAward?,
    val lastActivityAt: Instant?,
    /** Ganados con rareza global menor al 10 %, de todos los grupos. */
    val rareEarned: Int = 0,
    /** Promedio de la rareza global de los logros que la tienen; null si ninguno. */
    val meanRarity: Double? = null,
)

data class GameDetailData(
    val game: Game,
    /** Username de la cuenta de esa plataforma. */
    val accountName: String?,
    val raAward: RaGameAward?,
    val hasDetail: Boolean,
    /** Base primero, luego por group_id. */
    val groups: List<AchievementGroup>,
    /** Por display_order. */
    val achievements: List<Achievement>,
    val unlocks: Map<AchievementKey, Unlock>,
    /**
     * Contadores del resumen (como en la lista: lo desconocido cuenta 0); null si el resumen no trajo ninguno.
     * Es lo que se muestra mientras no hay detalle.
     */
    val summary: Progress? = null,
)

/**
 * Datos del ultimo guardado de detalle de un juego; [syncedAt] nulo = solo tiene resumen. [counts] solo
 * si se conocian ambos contadores; [earned] tambien cuando el total era desconocido (Xbox, R7).
 */
data class DetailState(
    val syncedAt: Instant?,
    val activityAt: Instant?,
    val counts: Progress?,
    val earned: Int? = counts?.earned,
)

/** Un desbloqueo con fecha conocida, para la actividad reciente del Inicio. */
data class RecentUnlock(
    val game: GameKey,
    val gameTitle: String,
    val name: String,
    val iconUrl: String?,
    val tier: Tier?,
    val points: Int?,
    val at: Instant,
)

enum class SyncErrorKind { UNAUTHORIZED, NETWORK, RATE_LIMITED, UNEXPECTED }

/** [message] solo para UNAUTHORIZED (texto propio, sin datos de la API). */
data class SyncError(val kind: SyncErrorKind, val message: String?, val at: Instant)

data class GameSummaryRow(val game: Game, val raAward: RaGameAward?, val lastActivityAt: Instant?, val counts: Progress?)

/** Diagnóstico resumido del estado actual de la base de datos local. */
data class DatabaseStats(
    val accounts: Int,
    val gamesTotal: Int,
    val gamesWithDetail: Int,
    val gamesWithArt: Int,
    val achievementsTotal: Int,
    val unlocksTotal: Int,
    val unlocksUndated: Int,
)

/** Proyección ligera de un desbloqueo para agregaciones estadísticas (incluye los de fecha desconocida). */
data class UnlockStatRow(
    val key: AchievementKey,
    val gameTitle: String,
    val achievementName: String,
    val tier: Tier?,
    val points: Int?,
    val globalRarityPercent: Double?,
    /** `UNKNOWN_UNLOCK_TIME` cuando `unlocked_at == 0`. */
    val unlockedAt: Instant,
    val hardcoreAt: Instant?,
    val iconUrl: String? = null,
)

data class ProfileSnapshot(
    val platform: Platform,
    val at: Instant,
    val gamesCount: Int,
    val completedCount: Int,
    val unlocksCount: Int,
    val meanCompletion: Double?,
    val nativeLevel: Int?,
    val nativePoints: Int?,
)

interface AchievementRepository {
    /** Deja una sola cuenta por plataforma: borra las otras filas de esa plataforma. */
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
     * [activityAt] y [summaryCounts] son los del resumen que motivo esta descarga. [summaryEarned] es el
     * earned del resumen aunque su total sea desconocido; si hay [summaryCounts] manda su earned.
     */
    suspend fun saveGameDetail(
        game: Game,
        groups: List<AchievementGroup>,
        achievements: List<Achievement>,
        unlocks: List<Unlock>,
        syncedAt: Instant,
        activityAt: Instant?,
        summaryCounts: Progress? = null,
        summaryEarned: Int? = summaryCounts?.earned,
    )

    suspend fun detailSyncedAt(game: GameKey): Instant?

    /** Actividad registrada en el ultimo guardado de detalle (no la del resumen). */
    suspend fun storedLastActivity(game: GameKey): Instant?

    /** Contadores del resumen registrados en el ultimo guardado de detalle (no los del ultimo resumen). */
    suspend fun storedDetailCounts(game: GameKey): Progress?

    fun observeAccounts(): Flow<List<Account>>

    /** Orden: lastActivityAt descendente. */
    fun observeGames(platform: Platform?, limit: Int? = null): Flow<List<GameWithProgress>>

    /** Orden: lastActivityAt descendente (sin actividad al final), luego título. */
    fun observeGameList(): Flow<List<GameListEntry>>

    /** null si el juego no existe. Se vuelve a emitir cuando cambian el juego, su premio de RA o la cuenta. */
    fun observeGameDetail(key: GameKey): Flow<GameDetailData?>

    /** Los [limit] desbloqueos más recientes de todas las plataformas (sin los de fecha desconocida), de más nuevo a más viejo. */
    fun observeRecentUnlocks(limit: Int): Flow<List<RecentUnlock>>

    /** Fechas de desbloqueo conocidas posteriores a [since], de más vieja a más nueva; el agrupado por semanas lo hace la UI. */
    fun observeUnlockTimes(since: Instant): Flow<List<Instant>>

    suspend fun syncState(p: Platform): Instant?
    suspend fun setSyncState(p: Platform, lastSuccessAt: Instant)

    /** Última sincronización correcta por plataforma; se vuelve a emitir al cambiar. */
    fun observeSyncStates(): Flow<Map<Platform, Instant>>

    /** Como [saveGameSummary] para muchas filas, en una sola transaccion. */
    suspend fun saveGameSummaries(items: List<GameSummaryRow>)

    /** Estado de detalle de todos los juegos de la plataforma, en una sola consulta. */
    suspend fun detailStates(p: Platform): Map<GameKey, DetailState>

    suspend fun setSyncError(p: Platform, error: SyncError)
    suspend fun clearSyncError(p: Platform)
    fun observeSyncErrors(): Flow<Map<Platform, SyncError>>
    suspend fun accountOf(p: Platform): Account?

    /** Borra cuenta, juegos, logros, desbloqueos, premios, sync_state y sync_error de la plataforma. */
    suspend fun clearPlatform(p: Platform)

    /** Conteos globales de la base de datos local; se actualiza ante cualquier escritura relevante. */
    fun observeDatabaseStats(): Flow<DatabaseStats>

    /** Desbloqueos proyectados para estadísticas; incluye fecha desconocida (`UNKNOWN_UNLOCK_TIME`). */
    fun observeUnlockStats(platform: Platform? = null): Flow<List<UnlockStatRow>>

    /** Guarda la instantánea solo si no hay previa o si cambió algún valor relevante. */
    suspend fun saveProfileSnapshotIfChanged(snapshot: ProfileSnapshot)

    /** Instantáneas guardadas de perfil ordenadas cronológicamente (`at ASC`). */
    fun observeProfileSnapshots(platform: Platform? = null): Flow<List<ProfileSnapshot>>
}
