package dev.logros.connectors.psn

import dev.logros.core.connector.ConnectorError
import dev.logros.core.connector.GameDetail
import dev.logros.core.connector.GameSummary
import dev.logros.core.connector.PlatformConnector
import dev.logros.core.model.Account
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Conector de PSN. El [HttpClient] y el almacén de tokens se inyectan; los tokens nunca salen de [PsnApi]. */
class PsnConnector(
    http: HttpClient,
    tokens: PsnTokenStore,
    clock: Clock = Clock.System,
) : PlatformConnector {
    private val api = PsnApi(http, tokens, clock)

    override val platform: Platform = Platform.PSN
    override val detailPacing: Duration = 3.seconds

    override suspend fun fetchProfile(): Account {
        val summary = api.trophySummary()
        val accountId = summary.accountId?.takeIf { it.isNotBlank() }
            ?: throw ConnectorError.Unexpected("Respuesta inesperada de $PSN_SERVICE")
        // Dato accesorio: si falla (salvo Unauthorized, RateLimited, Network y cancelación) se usa el accountId.
        val profile = try {
            api.profile(accountId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: ConnectorError.Unauthorized) {
            throw e
        } catch (e: ConnectorError.RateLimited) {
            throw e
        } catch (e: ConnectorError.Network) {
            throw e
        } catch (e: Exception) {
            null
        }
        return buildPsnAccount(summary, accountId, profile)
    }

    /** npServiceName y título del último fetchGames de esta instancia. */
    private class Known(val service: String, val title: String)

    private val known = mutableMapOf<String, Known>()

    override suspend fun fetchGames(): List<GameSummary> {
        val titles = api.trophyTitles()
        val result = mutableListOf<GameSummary>()
        known.clear()
        for (t in titles) {
            val summary = t.toSummary() ?: continue
            result += summary
            known[summary.game.key.externalId] =
                Known(t.npServiceName?.takeIf { it.isNotBlank() } ?: "trophy", summary.game.title)
        }
        return result
    }

    override suspend fun fetchGameDetail(game: GameKey): GameDetail {
        val info = known[game.externalId] ?: throw ConnectorError.Unexpected("PSN: juego sin datos de servicio")
        val id = game.externalId
        // Solo un fallo inesperado (o una lista vacía) cae a un único grupo base; el resto se propaga.
        val groups = try {
            api.trophyGroups(id, info.service).trophyGroups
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
        val definitions = api.titleTrophies(id, info.service)
        val earned = api.earnedTrophies(id, info.service)
        return buildPsnDetail(game, info.title, groups, definitions, earned)
    }
}
