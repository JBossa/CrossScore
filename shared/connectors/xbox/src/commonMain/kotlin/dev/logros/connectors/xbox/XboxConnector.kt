package dev.logros.connectors.xbox

import dev.logros.core.connector.ConnectorError
import dev.logros.core.connector.GameDetail
import dev.logros.core.connector.GameSummary
import dev.logros.core.connector.PlatformConnector
import dev.logros.core.model.Account
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import io.ktor.client.HttpClient
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/** Conector de Xbox. El [HttpClient] y el almacén de tokens se inyectan; los tokens nunca salen de [XboxApi]. */
class XboxConnector(
    http: HttpClient,
    tokens: XboxTokenStore,
    clock: Clock = Clock.System,
) : PlatformConnector {
    private val api = XboxApi(http, tokens, clock)

    override val platform: Platform = Platform.XBOX
    override val detailPacing: Duration = 1500.milliseconds

    override suspend fun fetchProfile(): Account {
        val (user, xuid) = api.profile()
        return buildXboxAccount(user, xuid)
    }

    override suspend fun fetchGames(): List<GameSummary> = throw ConnectorError.Unexpected("Xbox: no implementado")

    override suspend fun fetchGameDetail(game: GameKey): GameDetail = throw ConnectorError.Unexpected("Xbox: no implementado")
}
