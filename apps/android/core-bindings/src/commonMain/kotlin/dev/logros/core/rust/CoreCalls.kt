package dev.logros.core.rust

import dev.logros.core.connector.ConnectorError
import dev.logros.core.ffi.CancelToken
import dev.logros.core.ffi.CoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Ejecuta una operación larga y bloqueante de la fachada en [Dispatchers.IO] con un [CancelToken].
 *
 * Si la corrutina que llama se cancela, marca el token como cancelado, espera a que [block] vuelva
 * para que Rust libere recursos y guardias antes de cerrar el token, y relanza la
 * [CancellationException].
 */
suspend fun <T> cancellableCall(block: (CancelToken) -> T): T {
    currentCoroutineContext().ensureActive()
    val token = CancelToken()
    try {
        val outcome: Result<T> = coroutineScope {
            val deferred = async(Dispatchers.IO) {
                runCatching { block(token) }
            }
            try {
                deferred.await()
            } catch (e: CancellationException) {
                token.cancel()
                withContext(NonCancellable) {
                    deferred.join()
                }
                throw e
            }
        }
        return outcome.getOrThrow()
    } catch (e: CancellationException) {
        throw e
    } catch (e: CoreException) {
        throw mapCoreException(e)
    } finally {
        token.close()
    }
}

/** Ejecuta una operación corta de la fachada en [Dispatchers.IO] traduciendo [CoreException]. */
internal suspend fun <T> coreCall(block: () -> T): T = withContext(Dispatchers.IO) {
    runCoreBlocking(block)
}

internal inline fun <T> runCoreBlocking(block: () -> T): T = try {
    block()
} catch (e: CoreException) {
    throw mapCoreException(e)
}

/** Mensaje de validación del core que se puede presentar al usuario. */
class CoreInputException(message: String) : IllegalArgumentException(message)

internal fun mapCoreException(e: CoreException): Throwable = when (e) {
    is CoreException.Cancelled -> CancellationException("Operación cancelada")
    is CoreException.Unauthorized -> ConnectorError.Unauthorized(e.detail)
    is CoreException.Network -> ConnectorError.Network()
    is CoreException.RateLimited -> ConnectorError.RateLimited(
        e.retryAfterSeconds?.coerceAtMost(Long.MAX_VALUE.toULong())?.toLong(),
    )
    is CoreException.InvalidInput -> CoreInputException(e.detail)
    is CoreException.Storage, is CoreException.NotFound ->
        IllegalStateException("Error de almacenamiento del core")
    is CoreException.UnsupportedDatabaseVersion ->
        IllegalStateException("Versión de base de datos no soportada")
    is CoreException.Closed -> IllegalStateException("El core está cerrado")
    is CoreException.Unexpected -> IllegalStateException("Error inesperado del core")
}
