package dev.logros.connectors.ra

import dev.logros.core.connector.ConnectorError
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class RaApiMessagesTest {
    @Test
    fun http500MessageIsExactUtf8() = runTest {
        val api = RaApi(HttpClient(MockEngine { respond("x", HttpStatusCode.InternalServerError) }), "u", "k")
        val e = assertFailsWith<ConnectorError.Unexpected> { api.completionPage(0) }
        assertEquals("RetroAchievements respondió HTTP 500", e.message)
    }
}
