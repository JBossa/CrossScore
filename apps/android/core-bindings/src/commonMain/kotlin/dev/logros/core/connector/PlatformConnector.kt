package dev.logros.core.connector

sealed class ConnectorError(msg: String, cause: Throwable? = null) : Exception(msg, cause) {
    class Unauthorized(msg: String) : ConnectorError(msg)
    class RateLimited(val retryAfterSeconds: Long?) : ConnectorError("rate limited")

    /**
     * La causa se reemplaza por una copia saneada (solo el nombre de la clase): los mensajes
     * originales pueden contener la URL con la clave.
     */
    class Network(cause: Throwable? = null) :
        ConnectorError("network", cause?.let { RuntimeException(it::class.simpleName ?: "Throwable") })

    class Unexpected(msg: String) : ConnectorError(msg)
}
