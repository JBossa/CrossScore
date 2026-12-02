package dev.logros.connectors.xbox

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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class XboxAuthTest {
    private fun fixture(name: String): String =
        checkNotNull(this::class.java.getResource("/xbox/$name")) { "falta $name" }.readText()

    private var nowMs = 1_000_000L
    private val clock = object : Clock {
        override fun now(): Instant = Instant.fromEpochMilliseconds(nowMs)
    }
    private val sleeps = mutableListOf<Duration>()
    private val sleep: suspend (Duration) -> Unit = { sleeps += it; nowMs += it.inWholeMilliseconds }

    private class Reply(val status: HttpStatusCode, val body: String, val headers: Map<String, List<String>> = emptyMap())

    private fun ok(body: String, headers: Map<String, List<String>> = emptyMap()) = Reply(HttpStatusCode.OK, body, headers)
    private fun bad(body: String) = Reply(HttpStatusCode.BadRequest, body)

    private fun auth(seen: MutableList<HttpRequestData> = mutableListOf(), bodies: MutableList<String> = mutableListOf(), handler: (HttpRequestData) -> Reply): XboxAuth {
        val engine = MockEngine { req ->
            seen += req
            bodies += String(req.body.toByteArray())
            val r = handler(req)
            respond(r.body, r.status, headersOf(*r.headers.map { it.key to it.value }.toTypedArray()))
        }
        return XboxAuth(HttpClient(engine), clock, sleep)
    }

    private val code = XboxDeviceCode("ABCD1234", "https://www.microsoft.com/link", "DEVICE-CODE-SECRETO", 900, 5)

    private fun pending() = bad("""{"error":"authorization_pending","error_description":"x"}""")

    private val tokens = XboxTokens("REFRESH-SECRETO", "ACCESS-SECRETO", nowMs + 3_600_000, null, null, 0, null, null)

    @Test
    fun deviceCodeRequestFields() = runTest {
        val seen = mutableListOf<HttpRequestData>()
        val bodies = mutableListOf<String>()
        val a = auth(seen, bodies) { ok(fixture("device_code.json"), mapOf(HttpHeaders.SetCookie to listOf("MSPRequ=abc; path=/; HttpOnly"))) }
        val c = a.startDeviceCode()
        assertEquals("ABCD1234", c.userCode)
        assertEquals("https://www.microsoft.com/link", c.verificationUri)
        assertEquals("DEVICE-CODE-SECRETO", c.deviceCode)
        assertEquals(900, c.expiresInSeconds)
        assertEquals(5, c.intervalSeconds)
        val req = seen.single()
        assertEquals(HttpMethod.Post, req.method)
        assertEquals("login.live.com", req.url.host)
        assertEquals("/oauth20_connect.srf", req.url.encodedPath)
        val form = io.ktor.http.parseQueryString(bodies.single())
        assertEquals(XBOX_CLIENT_ID, form["client_id"])
        assertEquals(XBOX_SCOPE, form["scope"])
        assertEquals("device_code", form["response_type"])
    }

    @Test
    fun pollsUntilAuthorizedRespectingInterval() = runTest {
        val seen = mutableListOf<HttpRequestData>()
        val bodies = mutableListOf<String>()
        var polls = 0
        val a = auth(seen, bodies) { req ->
            when (req.url.encodedPath) {
                "/oauth20_connect.srf" -> ok(fixture("device_code.json"), mapOf(HttpHeaders.SetCookie to listOf("MSPRequ=abc; path=/; HttpOnly", "uaid=u1; path=/")))
                else -> if (++polls <= 2) pending() else ok(fixture("token.json"))
            }
        }
        val c = a.startDeviceCode()
        val t = a.awaitTokens(c)
        assertEquals(3, polls)
        assertEquals(listOf(5.seconds, 5.seconds), sleeps)
        assertEquals("REFRESH-SECRETO", t.refreshToken)
        assertEquals("ACCESS-SECRETO", t.accessToken)
        assertEquals(1_000_000L + 86_400_000L + 10_000L, t.accessExpiresAt)
        assertNull(t.xsts)
        val poll = seen.last()
        assertEquals("/oauth20_token.srf", poll.url.encodedPath)
        assertEquals(XBOX_CLIENT_ID, poll.url.parameters["client_id"])
        assertEquals("MSPRequ=abc; uaid=u1", poll.headers[HttpHeaders.Cookie])
        val form = io.ktor.http.parseQueryString(bodies.last())
        assertEquals(XBOX_CLIENT_ID, form["client_id"])
        assertEquals("DEVICE-CODE-SECRETO", form["device_code"])
        assertEquals("urn:ietf:params:oauth:grant-type:device_code", form["grant_type"])
    }

    @Test
    fun slowDownAddsFiveSeconds() = runTest {
        var polls = 0
        val a = auth { _ ->
            when (++polls) {
                1 -> bad("""{"error":"slow_down"}""")
                2 -> pending()
                else -> ok(fixture("token.json"))
            }
        }
        a.awaitTokens(code)
        assertEquals(listOf(10.seconds, 10.seconds), sleeps)
    }

    @Test
    fun expiredCodeIsUnauthorized() = runTest {
        val a = auth { pending() }
        val e = assertFailsWith<ConnectorError.Unauthorized> { a.awaitTokens(code.copy(expiresInSeconds = 12)) }
        assertEquals(XBOX_CODE_EXPIRED_MESSAGE, e.message)
        assertTrue(sleeps.isNotEmpty())
        val e2 = assertFailsWith<ConnectorError.Unauthorized> {
            auth { bad("""{"error":"expired_token"}""") }.awaitTokens(code)
        }
        assertEquals(XBOX_CODE_EXPIRED_MESSAGE, e2.message)
    }

    @Test
    fun declinedIsUnauthorized() = runTest {
        for (err in listOf("authorization_declined", "access_denied")) {
            val e = assertFailsWith<ConnectorError.Unauthorized> {
                auth { bad("""{"error":"$err"}""") }.awaitTokens(code)
            }
            assertEquals(XBOX_CODE_DECLINED_MESSAGE, e.message)
        }
    }

    @Test
    fun pollToleratesTransientNetworkAndRateLimit() = runTest {
        var polls = 0
        val a = auth { _ ->
            when (++polls) {
                1 -> throw java.io.IOException("red caida")
                2 -> Reply(HttpStatusCode.TooManyRequests, "", mapOf(HttpHeaders.RetryAfter to listOf("30")))
                3 -> Reply(HttpStatusCode.TooManyRequests, "")
                4 -> pending()
                else -> ok(fixture("token.json"))
            }
        }
        val t = a.awaitTokens(code)
        assertEquals(5, polls)
        assertEquals("ACCESS-SECRETO", t.accessToken)
        // red: el intervalo actual; 429: Retry-After si es mayor que el intervalo
        assertEquals(listOf(5.seconds, 30.seconds, 5.seconds, 5.seconds), sleeps)
    }

    @Test
    fun persistentNetworkFailureUntilDeadlineIsNetwork() = runTest {
        val a = auth { _ -> throw java.io.IOException("red caida") }
        assertFailsWith<ConnectorError.Network> { a.awaitTokens(code.copy(expiresInSeconds = 12)) }
        assertEquals(listOf(5.seconds, 5.seconds, 5.seconds), sleeps)
    }

    @Test
    fun unknownPollErrorIsUnexpectedWithoutBodyEcho() = runTest {
        val e = assertFailsWith<ConnectorError.Unexpected> {
            auth { bad("""{"error":"weird","error_description":"SECRETO-DEL-CUERPO"}""") }.awaitTokens(code)
        }
        assertFalse(e.message.orEmpty().contains("SECRETO"))
    }

    @Test
    fun refreshRequestAndRotation() = runTest {
        val seen = mutableListOf<HttpRequestData>()
        val bodies = mutableListOf<String>()
        val a = auth(seen, bodies) { ok(fixture("token.json")) }
        val t = a.refreshAccess(tokens.copy(userToken = "U", xsts = "X", xstsExpiresAt = 5, userHash = "h", xuid = "1"))
        val form = io.ktor.http.parseQueryString(bodies.single())
        assertEquals(XBOX_CLIENT_ID, form["client_id"])
        assertEquals("refresh_token", form["grant_type"])
        assertEquals("REFRESH-SECRETO", form["refresh_token"])
        assertEquals(XBOX_SCOPE, form["scope"])
        assertEquals("/oauth20_token.srf", seen.single().url.encodedPath)
        assertEquals("REFRESH-SECRETO", t.refreshToken)
        assertEquals(1_000_000L + 86_400_000L, t.accessExpiresAt)
        // se conservan los tokens de la cadena XSTS
        assertEquals("X", t.xsts)
        assertEquals("1", t.xuid)
    }

    @Test
    fun refreshKeepsOldRefreshTokenWhenNoneReturned() = runTest {
        val a = auth { ok("""{"token_type":"bearer","expires_in":3600,"access_token":"NUEVO"}""") }
        val t = a.refreshAccess(tokens)
        assertEquals("REFRESH-SECRETO", t.refreshToken)
        assertEquals("NUEVO", t.accessToken)
    }

    @Test
    fun refreshFailureIsSessionExpired() = runTest {
        for (status in listOf(HttpStatusCode.BadRequest, HttpStatusCode.Unauthorized)) {
            val e = assertFailsWith<ConnectorError.Unauthorized> {
                auth { Reply(status, """{"error":"invalid_grant"}""") }.refreshAccess(tokens)
            }
            assertEquals(XBOX_SESSION_EXPIRED_MESSAGE, e.message)
        }
    }

    @Test
    fun xstsChainUsesTPrefixAndStoresClaims() = runTest {
        val seen = mutableListOf<HttpRequestData>()
        val bodies = mutableListOf<String>()
        val a = auth(seen, bodies) { req ->
            when (req.url.host) {
                "user.auth.xboxlive.com" -> ok(fixture("user_token.json"))
                "xsts.auth.xboxlive.com" -> ok(fixture("xsts.json"))
                else -> error("host inesperado")
            }
        }
        val t = a.authorizeXsts(tokens)
        assertEquals("USER-TOKEN-SECRETO", t.userToken)
        assertEquals("XSTS-SECRETO", t.xsts)
        assertEquals("1234567890123456789", t.userHash)
        assertEquals("2533274800000000", t.xuid)
        assertEquals(Instant.parse("2026-11-23T12:43:43.4420645Z").toEpochMilliseconds(), t.xstsExpiresAt)
        assertEquals("REFRESH-SECRETO", t.refreshToken)

        val (userReq, xstsReq) = seen
        assertEquals(HttpMethod.Post, userReq.method)
        assertEquals("/user/authenticate", userReq.url.encodedPath)
        assertEquals("1", userReq.headers["x-xbl-contract-version"])
        val userBody = Json.parseToJsonElement(bodies[0]).jsonObject
        assertEquals("http://auth.xboxlive.com", userBody["RelyingParty"]!!.jsonPrimitive.content)
        assertEquals("JWT", userBody["TokenType"]!!.jsonPrimitive.content)
        val props = userBody["Properties"]!!.jsonObject
        assertEquals("RPS", props["AuthMethod"]!!.jsonPrimitive.content)
        assertEquals("user.auth.xboxlive.com", props["SiteName"]!!.jsonPrimitive.content)
        assertEquals("t=ACCESS-SECRETO", props["RpsTicket"]!!.jsonPrimitive.content)

        assertEquals("/xsts/authorize", xstsReq.url.encodedPath)
        val xBody = Json.parseToJsonElement(bodies[1]).jsonObject
        assertEquals("http://xboxlive.com", xBody["RelyingParty"]!!.jsonPrimitive.content)
        val xProps = xBody["Properties"]!!.jsonObject
        assertEquals("RETAIL", xProps["SandboxId"]!!.jsonPrimitive.content)
        assertEquals("USER-TOKEN-SECRETO", xProps["UserTokens"]!!.jsonArray.single().jsonPrimitive.content)
    }

    @Test
    fun xstsErrorMapsToSpanishMessage() = runTest {
        fun failing(code: Long, viaHeader: Boolean) = auth { req ->
            if (req.url.host.startsWith("user")) ok(fixture("user_token.json"))
            else if (viaHeader) Reply(HttpStatusCode.Unauthorized, "", mapOf("x-err" to listOf(code.toString())))
            else Reply(HttpStatusCode.Unauthorized, fixture("xsts_error_2148916233.json").replace("2148916233", code.toString()))
        }
        val e = assertFailsWith<ConnectorError.Unauthorized> { failing(2148916233L, false).authorizeXsts(tokens) }
        assertEquals("Esta cuenta Microsoft no tiene perfil de Xbox. Créalo en xbox.com e inténtalo de nuevo.", e.message)
        val h = assertFailsWith<ConnectorError.Unauthorized> { failing(2148916238L, true).authorizeXsts(tokens) }
        assertEquals("Las cuentas de menores deben estar en una familia de Microsoft para usar Xbox Live.", h.message)
        val u = assertFailsWith<ConnectorError.Unauthorized> { failing(12345L, false).authorizeXsts(tokens) }
        assertEquals("No se pudo iniciar sesión en Xbox Live (código 12345).", u.message)
    }

    @Test
    fun xstsMessagesForKnownCodes() {
        assertEquals("Xbox Live no está disponible en tu país o región.", xstsErrorMessage(2148916235L))
        val age = "Microsoft pide verificar tu edad o tu cuenta tiene un límite de uso. Revísalo en account.microsoft.com."
        assertEquals(age, xstsErrorMessage(2148916236L))
        assertEquals(age, xstsErrorMessage(2148916237L))
    }

    @Test
    fun noSecretsInToStringOrMessages() = runTest {
        val all = listOf(code.toString(), tokens.toString(), tokens.copy(userToken = "U", xsts = "X").toString())
        for (s in all) {
            for (secret in listOf("DEVICE-CODE-SECRETO", "REFRESH-SECRETO", "ACCESS-SECRETO", "USER-TOKEN", "XSTS-SECRETO")) {
                assertFalse(s.contains(secret), s)
            }
        }
        assertTrue(code.toString().contains("ABCD1234"))
        val e = assertFailsWith<ConnectorError.Unauthorized> {
            auth { bad("""{"error":"invalid_grant","refresh_token":"REFRESH-SECRETO"}""") }.refreshAccess(tokens)
        }
        assertFalse(e.message.orEmpty().contains("SECRETO"))
    }

    @Test
    fun userTokenBadRequestIsSessionExpired() = runTest {
        val e = assertFailsWith<ConnectorError.Unauthorized> {
            auth { Reply(HttpStatusCode.BadRequest, "") }.authorizeXsts(tokens)
        }
        assertEquals(XBOX_SESSION_EXPIRED_MESSAGE, e.message)
    }

    @Test
    fun deviceCodeIntervalIsAtLeastOneSecond() = runTest {
        var polls = 0
        val a = auth { _ -> if (++polls <= 2) pending() else ok(fixture("token.json")) }
        a.awaitTokens(code.copy(intervalSeconds = 0))
        assertEquals(listOf(1.seconds, 1.seconds), sleeps)
    }

    @Test
    fun tokensJsonRoundTrip() = runTest {
        val t = tokens.copy(userToken = "U", xsts = "X", xstsExpiresAt = 9, userHash = "h", xuid = "1")
        assertEquals(t, XboxTokens.fromJson(t.toJson()))
        assertNull(XboxTokens.fromJson("no es json"))
        val store = MemoryXboxTokenStore(null)
        assertNull(store.load())
        store.save(t)
        assertNotNull(store.load())
    }
}
