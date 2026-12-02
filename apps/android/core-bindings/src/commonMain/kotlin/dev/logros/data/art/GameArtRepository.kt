package dev.logros.data.art

import dev.logros.core.art.GameArt
import dev.logros.core.model.GameKey
import kotlinx.coroutines.flow.Flow
import kotlin.time.Instant

/** Arte (SteamGridDB) guardado por juego. */
interface GameArtRepository {
    /** Solo los juegos con arte encontrado. */
    fun observeArt(): Flow<Map<GameKey, GameArt>>

    suspend fun saveFound(key: GameKey, art: GameArt, at: Instant)
    suspend fun saveNotFound(key: GameKey, at: Instant)
}
