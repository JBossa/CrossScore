package dev.logros.core.art

/** Arte de un juego en una fuente externa; cualquier URL puede faltar. */
data class GameArt(
    val sgdbId: Long?,
    val heroUrl: String?,
    val logoUrl: String?,
    val portraitUrl: String?,
    val portraitThumbUrl: String? = null,
)
