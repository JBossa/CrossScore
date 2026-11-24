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
        val recent = optional { api.recentlyPlayed(steamId) }
        return player.toAccount(steamId, badges, items, recent)
    }

    /** Nombres del último fetchGames de esta instancia, para titular el detalle. */
    private val titles = mutableMapOf<String, String>()

    override suspend fun fetchGames(): List<GameSummary> {
        val summaries = api.ownedGames(steamId)
            .filter { (it.playtimeForever ?: 0L) > 0L || (it.rtimeLastPlayed ?: 0L) > 0L }
            .mapNotNull { it.toSummary() }
        titles.clear()
        summaries.forEach { titles[it.game.key.externalId] = it.game.title }
        return summaries
    }

    override suspend fun fetchGameDetail(game: GameKey): GameDetail {
        val appId = game.externalId
        val schema = api.schema(appId)
        if (schema.availableGameStats?.achievements.isNullOrEmpty()) {
            // Sin logros no hay nada que pedir: ahorra 2 llamadas por juego. El perfil privado ya lo detecta
            // GetOwnedGames al principio de cada sincronización.
            val title = titles[appId] ?: schema.gameName?.takeIf { it.isNotBlank() } ?: appId
            return buildSteamDetail(game, title, schema, null, emptyList())
        }
        val stats = api.playerAchievements(steamId, appId)
        val percents = try {
            api.globalPercentages(appId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: ConnectorError.Unauthorized) {
            throw e
        } catch (e: ConnectorError.RateLimited) {
            throw e
        } catch (e: ConnectorError.Network) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
        val title = titles[appId]
            ?: stats?.gameName?.takeIf { it.isNotBlank() }
            ?: schema.gameName?.takeIf { it.isNotBlank() }
            ?: appId
        return buildSteamDetail(game, title, schema, stats, percents)
    }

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
