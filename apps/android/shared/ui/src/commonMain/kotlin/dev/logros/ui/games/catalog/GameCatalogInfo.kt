package dev.logros.ui.games.catalog

import dev.logros.core.model.GameMetadata
import io.ktor.http.URLProtocol
import io.ktor.http.Url

data class GameCatalogInfo(
    val igdbId: Long? = null,
    val summary: String? = null,
    val translateSummary: Boolean = false,
    val releaseDate: String? = null,
    val developers: List<String> = emptyList(),
    val publishers: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
    val screenshots: List<String> = emptyList(),
    val nativeCoverUrl: String? = null,
    val igdbCoverUrl: String? = null,
    val nativeHeroUrl: String? = null,
    val igdbHeroUrl: String? = null,
) {
    val hasEditorialInfo: Boolean get() = summary != null || releaseDate != null || developers.isNotEmpty() ||
        publishers.isNotEmpty() || genres.isNotEmpty() || screenshots.isNotEmpty()
}

internal fun combineCatalogInfo(native: GameMetadata?, igdb: GameMetadata?, preferIgdb: Boolean = false): GameCatalogInfo {
    val preferred = if (preferIgdb) listOfNotNull(igdb, native) else listOfNotNull(native, igdb)
    val summarySource = preferred.firstOrNull { !it.summary.isNullOrBlank() }
    return GameCatalogInfo(
        igdbId = igdb?.igdbId,
        summary = summarySource?.summary,
        translateSummary = summarySource?.igdbId != null,
        releaseDate = preferred.firstNotNullOfOrNull { it.releaseDate?.takeIf(String::isNotBlank) },
        developers = preferred.firstOrNull { it.developers.isNotEmpty() }?.developers.orEmpty(),
        publishers = preferred.firstOrNull { it.publishers.isNotEmpty() }?.publishers.orEmpty(),
        genres = preferred.firstOrNull { it.genres.isNotEmpty() }?.genres.orEmpty(),
        screenshots = preferred.flatMap { it.screenshots }.distinct().filter(::isHttpsImage).take(24),
        nativeCoverUrl = native?.coverUrl,
        igdbCoverUrl = igdb?.coverUrl,
        nativeHeroUrl = native?.heroUrl,
        igdbHeroUrl = igdb?.heroUrl,
    )
}

internal fun isHttpsImage(value: String): Boolean = runCatching {
    val url = Url(value)
    value.startsWith("https://", ignoreCase = true) && url.protocol == URLProtocol.HTTPS &&
        url.host.isNotEmpty() && url.user == null && url.password == null
}.getOrDefault(false)
