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

    override suspend fun fetchGames(): List<GameSummary> {
        val result = mutableListOf<GameSummary>()
        var offset = 0
        while (true) {
            val page = api.completionPage(offset)
            if (page.results.isEmpty()) break
            result += page.results.map { it.toSummary() }
            offset += page.results.size
            if (offset >= page.total) break
        }
        return result
    }

    override suspend fun fetchGameDetail(game: GameKey): GameDetail =
        api.gameProgress(game.externalId).toDetail(game)
}
