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

    override suspend fun fetchGames(): List<GameSummary> = throw ConnectorError.Unexpected("PSN: no implementado")

    override suspend fun fetchGameDetail(game: GameKey): GameDetail =
        throw ConnectorError.Unexpected("PSN: no implementado")
}
