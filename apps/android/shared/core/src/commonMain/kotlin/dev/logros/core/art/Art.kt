package dev.logros.core.art

import dev.logros.core.model.Game

/** Arte de un juego en una fuente externa; cualquier URL puede faltar. */
data class GameArt(
    val sgdbId: Long?,
    val heroUrl: String?,
    val logoUrl: String?,
    val portraitUrl: String?,
    val portraitThumbUrl: String? = null,
)

interface ArtSource {
    /** `null` si la fuente no encontró el juego; propaga `ConnectorError`. */
    suspend fun find(game: Game): GameArt?
}
