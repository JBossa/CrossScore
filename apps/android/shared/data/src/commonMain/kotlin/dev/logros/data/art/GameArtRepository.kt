package dev.logros.data.art

import dev.logros.core.art.GameArt
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import dev.logros.core.model.Platform
import dev.logros.data.db.LogrosDatabase
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/** Cada cuánto se vuelve a buscar un juego «no encontrado». */
val ART_RETRY_NOT_FOUND = 30.days

/** Cada cuánto se vuelve a buscar un juego cuya búsqueda falló. */
val ART_RETRY_FAILED = 1.days

/** Arte (SteamGridDB) guardado por juego, con reintento de los «no encontrados». */
interface GameArtRepository {
    /** Solo los juegos con arte encontrado. */
    fun observeArt(): Flow<Map<GameKey, GameArt>>

    /** Juegos sin fila de arte, o «no encontrados» hace más de [retryNotFoundAfter]; los más recientes primero. */
    suspend fun gamesNeedingArt(now: Instant, retryNotFoundAfter: Duration, limit: Int): List<Game>

    suspend fun saveFound(key: GameKey, art: GameArt, at: Instant)
    suspend fun saveNotFound(key: GameKey, at: Instant)
    /**
     * Un fallo puntual de ese juego (no un «no encontrado»): se reintenta a los [ART_RETRY_FAILED], no a los
     * [ART_RETRY_NOT_FOUND]. Sin cambio de esquema: guarda found = 0 con una fecha adelantada.
     */
    suspend fun saveFailed(key: GameKey, at: Instant)
}

class SqlGameArtRepository(
    db: LogrosDatabase,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : GameArtRepository {
    private val q = db.logrosQueries

    override fun observeArt(): Flow<Map<GameKey, GameArt>> =
        q.selectFoundArt().asFlow().mapToList(dispatcher).map { rows ->
            rows.associate {
                GameKey(Platform.valueOf(it.platform), it.game_id) to
                    GameArt(it.sgdb_id, it.hero_url, it.logo_url, it.portrait_url, it.portrait_thumb_url)
            }
        }

    override suspend fun gamesNeedingArt(now: Instant, retryNotFoundAfter: Duration, limit: Int): List<Game> =
        withContext(dispatcher) {
            val before = (now - retryNotFoundAfter).toEpochMilliseconds()
            q.selectGamesNeedingArt(before, limit.toLong()).executeAsList().map {
                Game(
                    GameKey(Platform.valueOf(it.platform), it.external_id), it.title, it.cover_url, it.icon_url,
                    it.sub_platform, it.last_played_at?.let(Instant::fromEpochMilliseconds), it.playtime_minutes?.toInt(),
                )
            }
        }

    override suspend fun saveFound(key: GameKey, art: GameArt, at: Instant): Unit = withContext(dispatcher) {
        q.upsertGameArt(
            key.platform.name, key.externalId, art.sgdbId, art.heroUrl, art.logoUrl, art.portraitUrl, art.portraitThumbUrl,
            at.toEpochMilliseconds(), 1L,
        )
        Unit
    }

    override suspend fun saveNotFound(key: GameKey, at: Instant): Unit = withContext(dispatcher) {
        q.upsertGameArt(key.platform.name, key.externalId, null, null, null, null, null, at.toEpochMilliseconds(), 0L)
        Unit
    }

    override suspend fun saveFailed(key: GameKey, at: Instant): Unit =
        saveNotFound(key, at - (ART_RETRY_NOT_FOUND - ART_RETRY_FAILED))
}
