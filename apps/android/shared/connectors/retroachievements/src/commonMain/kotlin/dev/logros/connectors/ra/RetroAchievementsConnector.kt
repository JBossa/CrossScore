package dev.logros.connectors.ra

import dev.logros.core.connector.ConnectorError
import dev.logros.core.connector.GameDetail
import dev.logros.core.connector.GameSummary
import dev.logros.core.connector.PlatformConnector
import dev.logros.core.model.Account
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import io.ktor.client.HttpClient

/** Conector de RetroAchievements. El [HttpClient] se inyecta; no se instala nada global. */
class RetroAchievementsConnector(
    http: HttpClient,
    private val username: String,
    apiKey: String,
) : PlatformConnector {
    private val api = RaApi(http, username, apiKey)

    override val platform: Platform = Platform.RETROACHIEVEMENTS

    override suspend fun fetchProfile(): Account {
        val dto = api.profile()
        // Sin "User" en el perfil = credenciales no válidas (404/`[]`/`{}` ya se mapean en RaApi.profile).
        if (dto.user.isNullOrBlank()) throw ConnectorError.Unauthorized(RA_UNAUTHORIZED_MESSAGE)
        return dto.toAccount(username)
    }

    /**
     * Une dos fuentes: el progreso de compleción (contadores y premios) y los jugados recientemente,
     * porque RA omite del primero los juegos sin logros desbloqueados.
     */
    override suspend fun fetchGames(): List<GameSummary> {
        val byId = LinkedHashMap<Long, GameSummary>()
        var offset = 0
        while (true) {
            val page = api.completionPage(offset)
            if (page.results.isEmpty()) break
            page.results.forEach { byId[it.gameId] = it.toSummary() }
            offset += page.results.size
            if (offset >= page.total) break
        }
        offset = 0
        val seenRecent = HashSet<Long>()
        while (true) {
            val page = api.recentlyPlayedPage(offset)
            // Si RA repitiera una página (offset ignorado), se corta en vez de pedir sin fin.
            if (page.count { seenRecent.add(it.gameId) } == 0) break
            for (r in page) {
                val existing = byId[r.gameId]
                byId[r.gameId] = if (existing == null) r.toSummary() else existing.withLastPlayed(parseRaDate(r.lastPlayed))
            }
            if (page.size < RA_RECENT_PAGE_SIZE) break
            offset += page.size
        }
        return byId.values.toList()
    }

    override suspend fun fetchGameDetail(game: GameKey): GameDetail =
        api.gameProgress(game.externalId).toDetail(game)
}
