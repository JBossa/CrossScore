package dev.logros.ui.link

import dev.logros.core.connector.ConnectorError
import dev.logros.core.connector.PlatformConnector
import dev.logros.data.secrets.SecretKeys
import kotlin.coroutines.cancellation.CancellationException

/**
 * Valida perfil y clave de Steam antes de guardar: resolver SteamID, `fetchProfile()` y `fetchGames()`
 * (este último detecta los detalles de juego privados). Nunca incluye la clave en mensajes.
 */
class SteamLinkViewModel(
    private val resolve: suspend (apiKey: String, input: String) -> String,
    private val connectorFactory: (steamId: String, apiKey: String) -> PlatformConnector,
    private val linker: AccountLinker,
) {
    suspend fun link(profileInput: String, apiKey: String): LinkResult {
        val input = profileInput.trim()
        val key = apiKey.trim()
        if (input.isEmpty() || key.isEmpty()) {
            return LinkResult.Error("Escribe tu perfil de Steam y tu clave de Steam Web API")
        }
        var steamId = ""
        val profile = try {
            steamId = resolve(key, input)
            val connector = connectorFactory(steamId, key)
            val p = connector.fetchProfile()
            connector.fetchGames() // falla con mensaje claro si los detalles de juego son privados
            p
        } catch (e: CancellationException) {
            throw e
        } catch (e: ConnectorError.Unauthorized) {
            return LinkResult.Error(e.message ?: "Perfil o clave de Steam inválidos")
        } catch (e: ConnectorError.Network) {
            return LinkResult.Error(NETWORK_ERROR_MESSAGE)
        } catch (e: Exception) {
            return LinkResult.Error("No se pudo validar la cuenta. Inténtalo de nuevo.")
        }
        return linker.complete(profile, mapOf(SecretKeys.STEAM_ID to steamId, SecretKeys.STEAM_API_KEY to key))
    }
}
