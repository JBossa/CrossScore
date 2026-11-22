package dev.logros.connectors.psn

import dev.logros.core.connector.ConnectorError
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.time.Clock
import kotlin.time.Instant

class PsnAuthTest {
    private fun fixture(name: String): String =
        checkNotNull(this::class.java.getResource("/psn/$name")) { "falta $name" }.readText()

    private val clock = object : Clock {
        override fun now(): Instant = Instant.fromEpochMilliseconds(1_000_000)
    }

    private fun auth(handler: (HttpRequestData) -> Pair<HttpStatusCode, Pair<String, Map<String, String>>>, seen: MutableList<HttpRequestData> = mutableListOf()): PsnAuth {
        val engine = MockEngine { req ->
            seen += req
            val (status, rest) = handler(req)
            val (body, headers) = rest
            respond(body, status, headersOf(*headers.map { it.key to listOf(it.value) }.toTypedArray()))
        }
        return PsnAuth(HttpClient(engine), clock)
    }

    @Test
    fun cleanNpssoAcceptsRawQuotedAndJson() {
        assertEquals("abc", cleanNpsso("abc"))
        assertEquals("abc", cleanNpsso(" \"abc\" "))
        assertEquals("abc", cleanNpsso("{\"npsso\":\"abc\"}"))
        assertEquals("abc", cleanNpsso("  {\n \"npsso\" : \"abc\"\n}  "))
    }

    @Test
    fun codeFromNpssoReadsLocationWithoutFollowingRedirect() = runTest {
        val seen = mutableListOf<HttpRequestData>()
        val a = auth({
            HttpStatusCode.Found to ("" to mapOf(HttpHeaders.Location to "com.scee.psxandroid.scecompcall://redirect/?code=v3.XYZ&cid=1"))
        }, seen)
        assertEquals("v3.XYZ", a.codeFromNpsso("MI-NPSSO"))
        val req = seen.single()
        assertEquals(HttpMethod.Get, req.method)
        assertEquals("ca.account.sony.com", req.url.host)
        assertEquals("/api/authz/v3/oauth/authorize", req.url.encodedPath)
        assertEquals("npsso=MI-NPSSO", req.headers[HttpHeaders.Cookie])
        val p = req.url.parameters
        assertEquals("offline", p["access_type"])
        assertEquals(PSN_CLIENT_ID, p["client_id"])
        assertEquals(PSN_REDIRECT_URI, p["redirect_uri"])
        assertEquals("code", p["response_type"])
        assertEquals(PSN_SCOPE, p["scope"])
    }

    @Test
    fun invalidNpssoIsUnauthorized() = runTest {
        val noCode = auth({ HttpStatusCode.Found to ("" to mapOf(HttpHeaders.Location to "https://my.account.sony.com/error?x=1")) })
        val e1 = assertFailsWith<ConnectorError.Unauthorized> { noCode.codeFromNpsso("SECRETO-NPSSO") }
        assertEquals(PSN_INVALID_NPSSO_MESSAGE, e1.message)
        assertFalse(e1.toString().contains("SECRETO-NPSSO"))
        val ok200 = auth({ HttpStatusCode.OK to ("<html/>" to emptyMap()) })
        val e2 = assertFailsWith<ConnectorError.Unauthorized> { ok200.codeFromNpsso("SECRETO-NPSSO") }
        assertEquals(PSN_INVALID_NPSSO_MESSAGE, e2.message)
    }

    @Test
    fun tokensFromCodePostsFormWithBasicAuth() = runTest {
        val seen = mutableListOf<HttpRequestData>()
        val a = auth({ HttpStatusCode.OK to (fixture("tokens.json") to mapOf(HttpHeaders.ContentType to "application/json")) }, seen)
        val t = a.tokensFromCode("v3.XYZ")
        val req = seen.single()
        assertEquals(HttpMethod.Post, req.method)
        assertEquals("/api/authz/v3/oauth/token", req.url.encodedPath)
        assertEquals(PSN_BASIC_AUTH, req.headers[HttpHeaders.Authorization])
        val form = io.ktor.http.parseQueryString(req.body.toByteArray().decodeToString())
        assertEquals("v3.XYZ", form["code"])
        assertEquals(PSN_REDIRECT_URI, form["redirect_uri"])
        assertEquals("authorization_code", form["grant_type"])
        assertEquals("jwt", form["token_format"])
        assertEquals("ACCESS-TOKEN-1", t.accessToken)
        assertEquals(1_000_000L + 3599 * 1000L, t.accessExpiresAt)
        assertEquals("REFRESH-TOKEN-1", t.refreshToken)
        assertEquals(1_000_000L + 5183999 * 1000L, t.refreshExpiresAt)
    }

    @Test
    fun refreshPostsRefreshGrant() = runTest {
        val seen = mutableListOf<HttpRequestData>()
        val a = auth({ HttpStatusCode.OK to (fixture("tokens.json") to emptyMap()) }, seen)
        a.refresh("R-OLD")
        val form = io.ktor.http.parseQueryString(seen.single().body.toByteArray().decodeToString())
        assertEquals("R-OLD", form["refresh_token"])
        assertEquals("refresh_token", form["grant_type"])
        assertEquals("jwt", form["token_format"])
        assertEquals(PSN_SCOPE, form["scope"])
    }

    @Test
    fun refreshFailureIsSessionExpired() = runTest {
        for (status in listOf(HttpStatusCode.BadRequest, HttpStatusCode.Unauthorized)) {
            val a = auth({ status to (fixture("token_error.json") to emptyMap()) })
            val e = assertFailsWith<ConnectorError.Unauthorized> { a.refresh("R-SECRETO") }
            assertEquals(PSN_SESSION_EXPIRED_MESSAGE, e.message)
        }
    }

    @Test
    fun unreadableTokenResponseIsUnexpectedWithoutDetail() = runTest {
        val a = auth({ HttpStatusCode.OK to ("{\"access_token\":\"SECRETO\"" to emptyMap()) })
        val e = assertFailsWith<ConnectorError.Unexpected> { a.tokensFromCode("c") }
        assertFalse(e.toString().contains("SECRETO"))
    }

    @Test
    fun tokensToStringHidesSecrets() {
        val t = PsnTokens("ACC", 1, "REF", 2)
        assertEquals("PsnTokens(***)", t.toString())
    }

    @Test
    fun tokensJsonRoundTrip() {
        val t = PsnTokens("ACC", 1, "REF", 2)
        assertEquals(t, PsnTokens.fromJson(t.toJson()))
        assertNull(PsnTokens.fromJson("basura"))
        assertNull(PsnTokens.fromJson("{\"accessToken\":1}"))
    }

    @Test
    fun redirectParsing() {
        assertEquals("v3.XYZ", psnCodeFromRedirect("com.scee.psxandroid.scecompcall://redirect/?code=v3.XYZ&cid=1"))
        assertNull(psnCodeFromRedirect("com.scee.psxandroid.scecompcall://redirect/?error=access_denied"))
        assertNull(psnCodeFromRedirect("com.scee.psxandroid.scecompcall://redirect/?code="))
        assertNull(psnCodeFromRedirect("basura"))
    }
}
