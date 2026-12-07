package dev.logros.core.model

data class GameMetadata(
    val igdbId: Long? = null,
    val summary: String? = null,
    val releaseDate: String? = null,
    val developers: List<String> = emptyList(),
    val publishers: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
    val screenshots: List<String> = emptyList(),
    val coverUrl: String? = null,
    val heroUrl: String? = null,
)
