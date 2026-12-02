package dev.logros.ui.link

import dev.logros.core.connector.ConnectorError
import dev.logros.core.connector.PlatformConnector
import dev.logros.data.secrets.SecretKeys
import kotlin.coroutines.cancellation.CancellationException

sealed interface LinkResult {
    object Ok : LinkResult
    data class Error(val message: String) : LinkResult
}

const val NETWORK_ERROR_MESSAGE = "Sin conexión. Revisa tu internet e inténtalo de nuevo."
const val SAVE_ERROR_MESSAGE = "No se pudo guardar la cuenta. Inténtalo de nuevo."

/** Valida las credenciales con `fetchProfile()` antes de guardarlas. Nunca incluye la clave en mensajes. */
class RaLinkViewModel(
    private val connectorFactory: (String, String) -> PlatformConnector,
    private val linker: AccountLinker,
) {
    suspend fun link(username: String, apiKey: String): LinkResult {
        val user = username.trim()
        val key = apiKey.trim()
        if (user.isEmpty() || key.isEmpty()) {
            return LinkResult.Error("Escribe tu usuario y tu clave web de RetroAchievements")
        }
        val profile = try {
            connectorFactory(user, key).fetchProfile()
        } catch (e: CancellationException) {
            throw e
        } catch (e: ConnectorError.Unauthorized) {
            return LinkResult.Error(e.message ?: "Usuario o clave de RetroAchievements inválidos")
        } catch (e: ConnectorError.Network) {
            return LinkResult.Error(NETWORK_ERROR_MESSAGE)
        } catch (e: Exception) {
            return LinkResult.Error("No se pudo validar la cuenta. Inténtalo de nuevo.")
        }
        return linker.complete(profile, mapOf(SecretKeys.RA_USERNAME to user, SecretKeys.RA_API_KEY to key))
    }
}
