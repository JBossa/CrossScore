package dev.logros.core.rust

import dev.logros.core.ffi.SecretStore as FfiSecretStore
import dev.logros.core.ffi.SecretStoreException
import dev.logros.data.secrets.SecretStore
import kotlinx.coroutines.runBlocking

/**
 * Adapta el [SecretStore] suspendido de Kotlin al callback síncrono de UniFFI.
 *
 * Captura cualquier excepción y lanza [SecretStoreException.Failed] sin el texto original para
 * que ningún secreto ni detalle interno cruce la frontera FFI.
 */
internal class SecretStoreBridge(
    private val delegate: SecretStore,
) : FfiSecretStore {
    override fun get(key: String): String? = guard { runBlocking { delegate.get(key) } }

    override fun put(key: String, value: String) = guard { runBlocking { delegate.put(key, value) } }

    override fun remove(key: String) = guard { runBlocking { delegate.remove(key) } }

    private inline fun <T> guard(block: () -> T): T = try {
        block()
    } catch (_: Throwable) {
        throw SecretStoreException.Failed()
    }
}
