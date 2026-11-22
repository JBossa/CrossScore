package dev.logros.connectors.common

import dev.logros.core.connector.ConnectorError
import io.ktor.client.HttpClient
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.content.TextContent
import io.ktor.client.request.forms.submitForm
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.Parameters
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.CancellationException
import kotlinx.io.IOException
import kotlinx.serialization.json.Json

/** Respuesta ya leída. Nunca guarda la URL ni los encabezados de la petición. */
data class ApiResponse(
    val status: Int,
    val body: String,
    val retryAfterSeconds: Long?,
    /** Solo el encabezado Location (para flujos de redirección); ningún otro encabezado se expone. */
    val location: String? = null,
    /** Valores crudos de Set-Cookie (puede haber varios). Pueden ser secretos: no se imprimen. */
    val setCookies: List<String> = emptyList(),
    /** Encabezado `x-err` (errores de Xbox Live), si viene. */
    val xErr: String? = null,
) {
    /** El cuerpo y Location pueden llevar tokens o códigos de autorización: no se imprimen. */
    override fun toString(): String =
        "ApiResponse(status=$status, body=<${body.length} chars>, location=${if (location != null) "present" else "absent"}, retryAfterSeconds=$retryAfterSeconds)"
}

/**
 * Hace la petición y traduce los fallos de transporte: IOException o timeout → Network;
 * 429 → RateLimited(Retry-After); cualquier otra excepción → Unexpected("Error inesperado al llamar a $service").
 * No interpreta los demás códigos HTTP: eso lo decide cada conector.
 */
suspend fun HttpClient.apiGet(
    service: String,
    url: String,
    block: HttpRequestBuilder.() -> Unit = {},
): ApiResponse = execute(service) { get(url) { block() } }

/** Igual que [apiGet] pero con POST de formulario (application/x-www-form-urlencoded). */
suspend fun HttpClient.apiPostForm(
    service: String,
    url: String,
    form: Parameters,
    block: HttpRequestBuilder.() -> Unit = {},
): ApiResponse = execute(service) { submitForm(url, form) { block() } }

/** Igual que [apiGet] pero con POST de un cuerpo JSON ya serializado. */
suspend fun HttpClient.apiPostJson(
    service: String,
    url: String,
    jsonBody: String,
    block: HttpRequestBuilder.() -> Unit = {},
): ApiResponse = execute(service) {
    post(url) {
        setBody(TextContent(jsonBody, ContentType.Application.Json))
        block()
    }
}

private suspend fun execute(service: String, call: suspend () -> HttpResponse): ApiResponse {
    val response = try {
        call()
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
    return ApiResponse(
        response.status.value,
        body,
        retryAfter,
        response.headers[HttpHeaders.Location],
        response.headers.getAll(HttpHeaders.SetCookie).orEmpty(),
        response.headers["x-err"],
    )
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
