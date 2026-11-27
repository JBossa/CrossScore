package dev.logros.connectors.steamgriddb

import dev.logros.core.art.ArtSource
import dev.logros.core.art.GameArt
import dev.logros.core.model.Game
import dev.logros.core.model.Platform

class SteamGridDbArtSource(private val api: SteamGridDbApi) : ArtSource {
    /**
     * Steam prueba primero el appId (no depende del título); luego, o en las demás plataformas, se busca por el título
     * limpio, si no queda vacío. Un juego encontrado pero sin ninguna imagen cuenta como no encontrado: así se
     * reintenta pasado un tiempo, cuando quizá alguien ya ha subido arte.
     */
    override suspend fun find(game: Game): GameArt? {
        val id = (if (game.key.platform == Platform.STEAM) api.gameIdForSteamApp(game.key.externalId) else null)
            ?: cleanTitleForSearch(game.title).takeIf { it.isNotEmpty() }?.let { api.searchGameId(it) }
            ?: return null
        val hero = api.heroUrl(id)
        val logo = api.logoUrl(id)
        val portrait = api.portrait(id)
        if (hero == null && logo == null && portrait == null) return null
        return GameArt(
            sgdbId = id,
            heroUrl = hero,
            logoUrl = logo,
            portraitUrl = portrait?.url,
            portraitThumbUrl = portrait?.thumbUrl,
        )
    }
}
