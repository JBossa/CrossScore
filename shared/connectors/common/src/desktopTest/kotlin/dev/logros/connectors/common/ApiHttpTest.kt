package dev.logros.connectors.common

import dev.logros.core.connector.ConnectorError
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

class ApiHttpTest {
    @Serializable
    private data class Sample(val a: Int)

    @Test
    fun ioExceptionIsNetworkWithoutSecrets() = runTest {
        val client = HttpClient(MockEngine { throw IOException("https://x?key=SECRETO") })
        val e = assertFailsWith<ConnectorError.Network> { client.apiGet("Servicio", "https://x?key=SECRETO") }
        assertFalse(e.message.orEmpty().contains("SECRETO"))
        var cause: Throwable? = e
        while (cause != null) {
            assertFalse(cause.message.orEmpty().contains("SECRETO"))
            cause = cause.cause
        }
    }

    @Test
    fun status429ReadsRetryAfter() = runTest {
        val client = HttpClient(MockEngine {
            respond("", HttpStatusCode.TooManyRequests, headersOf(HttpHeaders.RetryAfter, "12"))
        })
        val e = assertFailsWith<ConnectorError.RateLimited> { client.apiGet("Servicio", "https://x") }
        assertEquals(12L, e.retryAfterSeconds)
    }

    @Test
    fun otherStatusesAreReturned() = runTest {
        val client = HttpClient(MockEngine { respond("x", HttpStatusCode.Forbidden) })
        assertEquals(ApiResponse(403, "x", null), client.apiGet("Servicio", "https://x"))
    }

    @Test
    fun unexpectedExceptionDoesNotLeakMessage() = runTest {
        val client = HttpClient(MockEngine { throw IllegalStateException("SECRETO") })
        val e = assertFailsWith<ConnectorError.Unexpected> { client.apiGet("Servicio", "https://x") }
        assertEquals("Error inesperado al llamar a Servicio", e.message)
    }

    @Test
    fun decodeFailureDoesNotLeakBody() {
        val e = assertFailsWith<ConnectorError.Unexpected> {
            Json.decodeOrUnexpected<Sample>("Servicio", "{\"a\": SECRETO")
        }
        assertFalse(e.message.orEmpty().contains("SECRETO"))
        assertEquals("Respuesta inesperada de Servicio", e.message)
    }

    @Test
    fun decodeSuccess() {
        assertEquals(Sample(3), Json.decodeOrUnexpected<Sample>("Servicio", "{\"a\":3}"))
        assertNull(null)
    }

    @Test
    fun apiResponseToStringHidesBodyAndLocation() {
        val r = ApiResponse(200, "token-SECRETO", null, "app://redirect?code=SECRETO")
        assertFalse(r.toString().contains("SECRETO"))
        assertEquals("ApiResponse(status=200, body=<13 chars>, location=present, retryAfterSeconds=null)", r.toString())
    }
}
