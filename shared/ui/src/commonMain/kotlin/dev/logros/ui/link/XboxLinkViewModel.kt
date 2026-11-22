package dev.logros.ui.link

import dev.logros.connectors.xbox.MemoryXboxTokenStore
import dev.logros.connectors.xbox.XboxAuth
import dev.logros.connectors.xbox.XboxDeviceCode
import dev.logros.connectors.xbox.XboxTokenStore
import dev.logros.core.connector.ConnectorError
import dev.logros.core.connector.PlatformConnector
import dev.logros.data.secrets.SecretKeys
import kotlin.coroutines.cancellation.CancellationException

sealed interface XboxLinkStep {
    /** El código que el usuario escribe en [uri]. Es lo único que se muestra. */
    data class ShowCode(val userCode: String, val uri: String) : XboxLinkStep
    data class Error(val message: String) : XboxLinkStep
}

private const val GENERIC_ERROR = "No se pudo validar la cuenta. Inténtalo de nuevo."

/**
 * Vincula Xbox con el flujo de código de dispositivo de Microsoft: [start] pide el código y [finish] espera a
 * que el usuario lo confirme, obtiene los tokens y valida la cuenta.
 *
 * Debe usarse la MISMA instancia de [XboxAuth] en [start] y [finish]: la cookie de la respuesta del código de
 * dispositivo vive en esa instancia y hay que reenviarla al sondear. Por eso el ViewModel conserva [auth] y el
 * código pendiente (solo en memoria) durante un intento de vinculación.
 *
 * La cancelación la hace la pantalla cancelando la corrutina de [finish]; en ese caso no se guarda nada.
 * Nunca incluye tokens ni el device_code en mensajes.
 */
class XboxLinkViewModel(
    private val auth: XboxAuth,
    private val connectorFactory: (XboxTokenStore) -> PlatformConnector,
    private val linker: AccountLinker,
) {
    private var pending: XboxDeviceCode? = null

    suspend fun start(): XboxLinkStep {
        pending = null
        return try {
            val code = auth.startDeviceCode()
            pending = code
            XboxLinkStep.ShowCode(code.userCode, code.verificationUri)
        } catch (e: CancellationException) {
            throw e
        } catch (e: ConnectorError.Unauthorized) {
            XboxLinkStep.Error(e.message ?: GENERIC_ERROR)
        } catch (e: ConnectorError.Network) {
            XboxLinkStep.Error(NETWORK_ERROR_MESSAGE)
        } catch (e: Exception) {
            XboxLinkStep.Error(GENERIC_ERROR)
        }
    }

    suspend fun finish(): LinkResult {
        val code = pending ?: return LinkResult.Error(GENERIC_ERROR)
        val store: MemoryXboxTokenStore
        val profile = try {
            val tokens = auth.authorizeXsts(auth.awaitTokens(code))
            store = MemoryXboxTokenStore(tokens)
            connectorFactory(store).fetchProfile()
        } catch (e: CancellationException) {
            throw e
        } catch (e: ConnectorError.Unauthorized) {
            return LinkResult.Error(e.message ?: GENERIC_ERROR)
        } catch (e: ConnectorError.Network) {
            return LinkResult.Error(NETWORK_ERROR_MESSAGE)
        } catch (e: Exception) {
            return LinkResult.Error(GENERIC_ERROR)
        }
        val finalTokens = store.load() ?: return LinkResult.Error(GENERIC_ERROR)
        val result = linker.complete(profile, mapOf(SecretKeys.XBOX_TOKENS to finalTokens.toJson()))
        if (result == LinkResult.Ok) pending = null
        return result
    }
}
