package dev.logros.connectors.common

import dev.logros.core.connector.ConnectorError
import io.ktor.client.HttpClient
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.CancellationException
import kotlinx.io.IOException
import kotlinx.serialization.json.Json

/** Respuesta ya leída. Nunca guarda la URL ni los encabezados de la petición. */
data class ApiResponse(val status: Int, val body: String, val retryAfterSeconds: Long?)

/**
 * Hace la petición y traduce los fallos de transporte: IOException o timeout → Network;
 * 429 → RateLimited(Retry-After); cualquier otra excepción → Unexpected("Error inesperado al llamar a $service").
 * No interpreta los demás códigos HTTP: eso lo decide cada conector.
 */
suspend fun HttpClient.apiGet(
    service: String,
    url: String,
    block: HttpRequestBuilder.() -> Unit = {},
): ApiResponse {
    val response = try {
        get(url) { block() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: ConnectorError) {
        throw e
    } catch (e: Exception) {
        throw e.toConnectorError("Error inesperado al llamar a $service")
    }
    val retryAfter = response.headers[HttpHeaders.RetryAfter]?.trim()?.toLongOrNull()
    if (response.status.value == 429) throw ConnectorError.RateLimited(retryAfter)
    val body = try {
        response.bodyAsText()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw e.toConnectorError("Respuesta ilegible de $service")
    }
    return ApiResponse(response.status.value, body, retryAfter)
}

/** Fallos de transporte y timeouts son Network (la causa se sanea en ConnectorError); el resto, Unexpected sin detalle. */
private fun Exception.toConnectorError(unexpectedMessage: String): ConnectorError = when (this) {
    is IOException,
    is HttpRequestTimeoutException,
    is ConnectTimeoutException,
    is SocketTimeoutException -> ConnectorError.Network(this)
    else -> ConnectorError.Unexpected(unexpectedMessage)
}

/** Decodifica o lanza Unexpected("Respuesta inesperada de $service") sin propagar el mensaje original. */
inline fun <reified T> Json.decodeOrUnexpected(service: String, text: String): T =
    try {
        decodeFromString<T>(text)
    } catch (e: Exception) {
        // No se propaga e: su mensaje puede contener fragmentos de la respuesta.
        throw ConnectorError.Unexpected("Respuesta inesperada de $service")
    }
