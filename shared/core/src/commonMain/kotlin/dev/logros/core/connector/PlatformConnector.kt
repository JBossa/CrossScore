package dev.logros.core.connector

import dev.logros.core.model.Account
import dev.logros.core.model.Achievement
import dev.logros.core.model.AchievementGroup
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.RaGameAward
import dev.logros.core.model.Unlock
import kotlin.time.Duration
import kotlin.time.Instant

data class GameSummary(
    val game: Game,
    /** Nulos: la plataforma no da los contadores en el resumen (Steam). */
    val earned: Int?,
    val total: Int?,
    val lastActivityAt: Instant?,
    val raAward: RaGameAward?,
)

data class GameDetail(
    val game: Game,
    val groups: List<AchievementGroup>,
    val achievements: List<Achievement>,
    val unlocks: List<Unlock>,
)

sealed class ConnectorError(msg: String, cause: Throwable? = null) : Exception(msg, cause) {
    class Unauthorized(msg: String) : ConnectorError(msg)
    class RateLimited(val retryAfterSeconds: Long?) : ConnectorError("rate limited")
    /** La causa se reemplaza por una copia saneada (solo el nombre de la clase): los mensajes originales pueden contener la URL con la clave. */
    class Network(cause: Throwable) : ConnectorError("network", RuntimeException(cause::class.simpleName ?: "Throwable"))
    class Unexpected(msg: String) : ConnectorError(msg)
}

interface PlatformConnector {
    val platform: Platform

    /** Pausa entre descargas de detalle (para plataformas con limite de peticiones). */
    val detailPacing: Duration get() = Duration.ZERO
    suspend fun fetchProfile(): Account

    /** Todos los juegos con actividad del usuario. */
    suspend fun fetchGames(): List<GameSummary>
    suspend fun fetchGameDetail(game: GameKey): GameDetail
}
