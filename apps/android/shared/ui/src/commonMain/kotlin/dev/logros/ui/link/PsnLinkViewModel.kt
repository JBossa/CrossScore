package dev.logros.ui.link

import dev.logros.connectors.psn.MemoryPsnTokenStore
import dev.logros.connectors.psn.PsnAuth
import dev.logros.connectors.psn.PsnTokenStore
import dev.logros.connectors.psn.PsnTokens
import dev.logros.connectors.psn.cleanNpsso
import dev.logros.core.connector.ConnectorError
import dev.logros.core.connector.PlatformConnector
import dev.logros.data.secrets.SecretKeys
import kotlin.coroutines.cancellation.CancellationException

/**
 * Valida la cuenta de PSN antes de guardar. El NPSSO y el código solo se usan para obtener tokens; lo único
 * que se guarda es el JSON de tokens (los finales: el conector pudo renovarlos al validar). Nunca incluye
 * NPSSO, código ni tokens en mensajes.
 */
class PsnLinkViewModel(
    private val auth: PsnAuth,
    private val connectorFactory: (PsnTokenStore) -> PlatformConnector,
    private val linker: AccountLinker,
) {
    suspend fun linkWithNpsso(input: String): LinkResult {
        val npsso = cleanNpsso(input)
        if (npsso.isEmpty()) return LinkResult.Error("Pega tu código NPSSO")
        return link { tokensFromCode(auth.codeFromNpsso(npsso)) }
    }

    suspend fun linkWithCode(code: String): LinkResult = link { tokensFromCode(code.trim()) }

    private suspend fun tokensFromCode(code: String): PsnTokens = auth.tokensFromCode(code)

    private suspend fun link(obtainTokens: suspend () -> PsnTokens): LinkResult {
        val store: MemoryPsnTokenStore
        val profile = try {
            store = MemoryPsnTokenStore(obtainTokens())
            connectorFactory(store).fetchProfile()
        } catch (e: CancellationException) {
            throw e
        } catch (e: ConnectorError.Unauthorized) {
            return LinkResult.Error(e.message ?: "No se pudo validar la cuenta. Inténtalo de nuevo.")
        } catch (e: ConnectorError.Network) {
            return LinkResult.Error(NETWORK_ERROR_MESSAGE)
        } catch (e: Exception) {
            return LinkResult.Error("No se pudo validar la cuenta. Inténtalo de nuevo.")
        }
        val finalTokens = store.load() ?: return LinkResult.Error("No se pudo validar la cuenta. Inténtalo de nuevo.")
        return linker.complete(profile, mapOf(SecretKeys.PSN_TOKENS to finalTokens.toJson()))
    }
}
