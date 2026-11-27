package dev.logros.connectors.steamgriddb

import dev.logros.core.connector.ConnectorError
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

class SteamGridDbApiTest {
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    private fun api(
        key: String = "k",
        seen: MutableList<HttpRequestData> = mutableListOf(),
        status: HttpStatusCode = HttpStatusCode.OK,
        body: String,
    ) = SteamGridDbApi(
        HttpClient(MockEngine { request -> seen.add(request); respond(body, status, jsonHeaders) }),
        key,
    )

    @Test
    fun sendsBearerKeyAndParsesSteamGame() = runTest {
        val seen = mutableListOf<HttpRequestData>()
        val id = api(seen = seen, body = """{"success":true,"data":{"id":5254,"name":"Portal 2"}}""")
            .gameIdForSteamApp("620")
        assertEquals(5254L, id)
        assertEquals("Bearer k", seen.single().headers[HttpHeaders.Authorization])
        assertEquals("/api/v2/games/steam/620", seen.single().url.encodedPath)
    }

    @Test
    fun searchEncodesTermAndTakesFirst() = runTest {
        val seen = mutableListOf<HttpRequestData>()
        val id = api(seen = seen, body = """{"success":true,"data":[{"id":11,"name":"A"},{"id":12,"name":"B"}]}""")
            .searchGameId("Metro 2033 Redux")
        assertEquals(11L, id)
        assertEquals("/api/v2/search/autocomplete/Metro%202033%20Redux", seen.single().url.encodedPath)
    }

    @Test
    fun portraitAsksPortraitFilters() = runTest {
        val seen = mutableListOf<HttpRequestData>()
        val url = api(seen = seen, body = """{"success":true,"data":[{"id":1,"url":"https://cdn/x.png"},{"id":2,"url":"https://cdn/y.png"}]}""")
            .portraitUrl(5254)
        assertEquals("https://cdn/x.png", url)
        val u = seen.single().url
        assertEquals("/api/v2/grids/game/5254", u.encodedPath)
        assertEquals("600x900", u.parameters["dimensions"])
        assertEquals("static", u.parameters["types"])
        assertEquals("false", u.parameters["nsfw"])
        assertEquals("false", u.parameters["humor"])
        assertEquals("false", u.parameters["epilepsy"])
    }

    @Test
    fun heroAndLogoUseTheirEndpoints() = runTest {
        val seen = mutableListOf<HttpRequestData>()
        val a = api(seen = seen, body = """{"success":true,"data":[{"id":1,"url":"https://cdn/h.png"}]}""")
        assertEquals("https://cdn/h.png", a.heroUrl(7))
        assertEquals("https://cdn/h.png", a.logoUrl(7))
        assertEquals(listOf("/api/v2/heroes/game/7", "/api/v2/logos/game/7"), seen.map { it.url.encodedPath })
        assertNull(seen[0].url.parameters["dimensions"])
        assertEquals("static", seen[1].url.parameters["types"])
    }

    @Test
    fun emptyListAndNotFoundAreNull() = runTest {
        assertNull(api(body = """{"success":true,"data":[]}""").portraitUrl(1))
        assertNull(api(body = """{"success":false,"errors":["x"]}""").gameIdForSteamApp("1"))
        assertNull(api(status = HttpStatusCode.NotFound, body = """{"success":false}""").gameIdForSteamApp("1"))
        assertNull(api(status = HttpStatusCode.NotFound, body = "").heroUrl(1))
    }

    @Test
    fun unauthorizedAndRateLimitedThrow() = runTest {
        assertFailsWith<ConnectorError.Unauthorized> {
            api(status = HttpStatusCode.Unauthorized, body = "{}").logoUrl(1)
        }
        assertFailsWith<ConnectorError.Unauthorized> {
            api(status = HttpStatusCode.Forbidden, body = "{}").logoUrl(1)
        }
        assertFailsWith<ConnectorError.RateLimited> {
            api(status = HttpStatusCode.TooManyRequests, body = "{}").logoUrl(1)
        }
    }

    @Test
    fun keyNeverAppearsInErrorsOrToString() = runTest {
        val key = "secreta123"
        val a = api(key = key, status = HttpStatusCode.Unauthorized, body = "{}")
        assertFalse(a.toString().contains(key))
        val e1 = assertFailsWith<ConnectorError.Unauthorized> { a.heroUrl(1) }
        assertFalse(e1.message.orEmpty().contains(key))
        val e2 = assertFailsWith<ConnectorError.Unexpected> {
            api(key = key, body = "no es json").heroUrl(1)
        }
        assertFalse(e2.message.orEmpty().contains(key))
        val failing = SteamGridDbApi(
            HttpClient(MockEngine { throw java.io.IOException("https://x?key=$key") }), key,
        )
        val e3 = assertFailsWith<ConnectorError.Network> { failing.heroUrl(1) }
        assertFalse(e3.message.orEmpty().contains(key))
        assertFalse(e3.cause?.message.orEmpty().contains(key))
    }

    @Test
    fun searchEncodesReservedAndNonAsciiCharacters() = runTest {
        val seen = mutableListOf<HttpRequestData>()
        val a = api(seen = seen, body = """{"success":true,"data":[{"id":1}]}""")
        a.searchGameId("Fate/Stay Night")
        a.searchGameId("Pokémon #1?")
        assertEquals("/api/v2/search/autocomplete/Fate%2FStay%20Night", seen[0].url.encodedPath)
        assertEquals("/api/v2/search/autocomplete/Pok%C3%A9mon%20%231%3F", seen[1].url.encodedPath)
    }

    @Test
    fun nullOrEmptyDataIsNullNotError() = runTest {
        assertNull(api(body = """{"success":true,"data":null}""").gameIdForSteamApp("1"))
        assertNull(api(body = """{"success":true,"data":[]}""").gameIdForSteamApp("1"))
        assertNull(api(body = """{"success":true,"data":null}""").searchGameId("x"))
        assertNull(api(body = """{"success":true,"data":null}""").heroUrl(1))
    }

    @Test
    fun wrongTypedDataIsUnexpectedNotNull() = runTest {
        val bodies = listOf(
            """{"success":true,"data":5}""",
            """{"success":true,"data":"x"}""",
            """{"success":true,"data":[{"id":"abc"}]}""",
            """{"success":true,"data":[{"id":"5"}]}""",
            """{"success":true,"data":[{"url":5}]}""",
            """{"success":true,"data":[5]}""",
            """{"success":true,"data":{"id":1}}""",
        )
        bodies.forEach { body ->
            assertFailsWith<ConnectorError.Unexpected>(body) { api(body = body).searchGameId("x") }
            assertFailsWith<ConnectorError.Unexpected>(body) { api(body = body).heroUrl(1) }
        }
        assertFailsWith<ConnectorError.Unexpected> {
            api(body = """{"success":true,"data":[{"id":1}]}""").gameIdForSteamApp("1")
        }
        assertFailsWith<ConnectorError.Unexpected> {
            api(body = """{"success":true,"data":{"id":"abc"}}""").gameIdForSteamApp("1")
        }
        assertNull(api(body = """{"success":false,"data":5}""").searchGameId("x"))
    }
}
