package dev.logros.connectors.steam

import dev.logros.core.connector.ConnectorError
import dev.logros.core.connector.GameDetail
import dev.logros.core.connector.GameSummary
import dev.logros.core.connector.PlatformConnector
import dev.logros.core.model.Account
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/** Conector de Steam. El [HttpClient] se inyecta; la clave solo viaja en el encabezado x-webapi-key. */
class SteamConnector(
    http: HttpClient,
    private val steamId: String,
    apiKey: String,
) : PlatformConnector {
    private val api = SteamApi(http, apiKey)

    override val platform: Platform = Platform.STEAM
    override val detailPacing: Duration = 200.milliseconds

    override suspend fun fetchProfile(): Account {
        val player = api.playerSummary(steamId) ?: throw ConnectorError.Unauthorized(STEAM_NOT_FOUND_MESSAGE)
        if (player.communityvisibilitystate != 3L) throw ConnectorError.Unauthorized(STEAM_PRIVATE_MESSAGE)
        val badges = optional { api.badges(steamId) }
        val items = optional { api.equippedItems(steamId) }
        return player.toAccount(steamId, badges, items)
    }

    override suspend fun fetchGames(): List<GameSummary> = throw ConnectorError.Unexpected("Steam: no implementado")

    override suspend fun fetchGameDetail(game: GameKey): GameDetail =
        throw ConnectorError.Unexpected("Steam: no implementado")

    /** Datos accesorios: cualquier fallo salvo Unauthorized (y la cancelación) deja el perfil sin ellos. */
    private suspend fun <T> optional(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: ConnectorError.Unauthorized) {
        throw e
    } catch (e: Exception) {
        null
    }
}
