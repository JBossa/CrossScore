package dev.logros.connectors.steamgriddb

import dev.logros.core.art.ArtSource
import dev.logros.core.art.GameArt
import dev.logros.core.model.Game
import dev.logros.core.model.Platform

class SteamGridDbArtSource(private val api: SteamGridDbApi) : ArtSource {
    override suspend fun find(game: Game): GameArt? {
        val clean = cleanTitleForSearch(game.title)
        if (clean.isEmpty()) return null
        val id = (if (game.key.platform == Platform.STEAM) api.gameIdForSteamApp(game.key.externalId) else null)
            ?: api.searchGameId(clean)
            ?: return null
        return GameArt(
            sgdbId = id,
            heroUrl = api.heroUrl(id),
            logoUrl = api.logoUrl(id),
            portraitUrl = api.portraitUrl(id),
        )
    }
}
