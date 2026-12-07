package dev.logros.ui.games.catalog

import dev.logros.ui.backlog.BacklogCatalog
import dev.logros.ui.backlog.BacklogGameDetails
import dev.logros.ui.backlog.BacklogTitle

internal class IgdbBacklogCatalog(private val catalog: IgdbCatalog) : BacklogCatalog {
    override suspend fun isConfigured(): Boolean = catalog.isConfigured()

    override suspend fun search(query: String): List<BacklogTitle> = catalog.searchBacklog(query).map { game ->
        BacklogTitle(
            id = game.id,
            name = game.title,
            coverUrl = game.metadata.coverUrl,
            year = game.metadata.releaseDate?.take(4),
            platforms = game.platforms,
            steamAppId = game.steamAppId,
            igdbSlug = game.slug,
        )
    }

    override suspend fun details(igdbId: Long): BacklogGameDetails? = catalog.getBacklogDetails(igdbId)?.let { game ->
        BacklogGameDetails(
            id = game.id,
            name = game.title,
            coverUrl = game.metadata.coverUrl,
            year = game.metadata.releaseDate?.take(4),
            releaseDate = game.metadata.releaseDate,
            platforms = game.platforms,
            summary = game.metadata.summary,
            genres = game.metadata.genres,
            developers = game.metadata.developers,
            publishers = game.metadata.publishers,
            images = (game.metadata.screenshots + listOfNotNull(game.metadata.heroUrl)).distinct(),
            steamAppId = game.steamAppId,
            igdbSlug = game.slug,
        )
    }
}
