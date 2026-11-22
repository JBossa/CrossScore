package dev.logros.ui.link

import dev.logros.core.connector.ConnectorError
import dev.logros.core.connector.PlatformConnector
import dev.logros.data.secrets.SecretKeys
import dev.logros.data.secrets.SecretStore
import kotlin.coroutines.cancellation.CancellationException

sealed interface LinkResult {
    object Ok : LinkResult
    data class Error(val message: String) : LinkResult
}

const val NETWORK_ERROR_MESSAGE = "Sin conexión. Revisa tu internet e inténtalo de nuevo."
const val SAVE_ERROR_MESSAGE = "No se pudo guardar la cuenta. Inténtalo de nuevo."

/** Valida las credenciales con `fetchProfile()` antes de guardarlas. Nunca incluye la clave en mensajes. */
class RaLinkViewModel(
    private val secrets: SecretStore,
    private val connectorFactory: (String, String) -> PlatformConnector,
    private val onLinked: suspend () -> Unit,
) {
    suspend fun link(username: String, apiKey: String): LinkResult {
        val user = username.trim()
        val key = apiKey.trim()
        if (user.isEmpty() || key.isEmpty()) {
            return LinkResult.Error("Escribe tu usuario y tu clave web de RetroAchievements")
        }
        try {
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
        try {
            secrets.put(SecretKeys.RA_USERNAME, user)
            secrets.put(SecretKeys.RA_API_KEY, key)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // No dejar una cuenta a medio guardar; el error original no se muestra (podría traer datos).
            try {
                secrets.remove(SecretKeys.RA_USERNAME)
                secrets.remove(SecretKeys.RA_API_KEY)
            } catch (cleanup: CancellationException) {
                throw cleanup
            } catch (cleanup: Exception) {
                // Si tampoco se puede limpiar, la cuenta sigue sin vincular: onLinked no se llama.
            }
            return LinkResult.Error(SAVE_ERROR_MESSAGE)
        }
        onLinked()
        return LinkResult.Ok
    }
}
