package dev.logros.connectors.xbox

import dev.logros.core.connector.ConnectorError
import dev.logros.core.model.Platform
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
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant

class XboxProfileTest {
    private fun fixture(name: String): String =
        checkNotNull(this::class.java.getResource("/xbox/$name")) { "falta $name" }.readText()

    private val clock = object : Clock {
        override fun now(): Instant = Instant.fromEpochMilliseconds(1_000_000)
    }

    private class Store(var tokens: XboxTokens?, val log: MutableList<String>, val failSave: Boolean = false) : XboxTokenStore {
        override suspend fun load(): XboxTokens? = tokens
        override suspend fun save(tokens: XboxTokens) {
            log += "save"
            if (failSave) throw IllegalStateException("disco lleno OLD-REFRESH")
            this.tokens = tokens
        }
    }

    private val valid = XboxTokens("OLD-REFRESH", "OLD-ACCESS", 1_000_000 + 3_600_000, "OLD-USER", "OLD-XSTS", 1_000_000 + 50_000_000, "OLD-UHS", "2533274800000000")

    private fun connector(
        store: Store,
        urls: MutableList<String> = mutableListOf(),
        seen: MutableList<HttpRequestData> = mutableListOf(),
        handler: (HttpRequestData) -> Pair<HttpStatusCode, String> = ::ok,
    ): XboxConnector {
        val engine = MockEngine { req ->
            urls += req.url.toString()
            seen += req
            store.log += when (req.url.host) {
                "login.live.com" -> "refresh"
                "user.auth.xboxlive.com" -> "user"
                "xsts.auth.xboxlive.com" -> "xsts"
                else -> "api:${req.headers[HttpHeaders.Authorization]}"
            }
            val (status, body) = handler(req)
            respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        return XboxConnector(HttpClient(engine), store, clock)
    }

    private fun ok(req: HttpRequestData): Pair<HttpStatusCode, String> = when (req.url.host) {
        "login.live.com" -> HttpStatusCode.OK to fixture("token.json")
        "user.auth.xboxlive.com" -> HttpStatusCode.OK to fixture("user_token.json")
        "xsts.auth.xboxlive.com" -> HttpStatusCode.OK to fixture("xsts.json")
        "profile.xboxlive.com" -> HttpStatusCode.OK to fixture("profile.json")
        else -> HttpStatusCode.NotFound to ""
    }

    private val goodApi = "api:XBL3.0 x=1234567890123456789;XSTS-SECRETO"

    @Test
    fun mapsProfileWithGamerscore() = runTest {
        val seen = mutableListOf<HttpRequestData>()
        val c = connector(Store(valid, mutableListOf()), seen = seen)
        assertEquals(Platform.XBOX, c.platform)
        assertEquals(1500.milliseconds, c.detailPacing)
        val a = c.fetchProfile()
        assertEquals(Platform.XBOX, a.platform)
        assertEquals("2533274800000000", a.externalId)
        assertEquals("Jugador", a.username)
        assertEquals("https://images-eds-ssl.xboxlive.com/image?url=avatar-de-prueba", a.avatarUrl)
        assertEquals(mapOf("gamerscore" to "12345"), a.nativeStats)
        val req = seen.single()
        assertEquals("profile.xboxlive.com", req.url.host)
        assertEquals("/users/xuid(2533274800000000)/profile/settings", req.url.encodedPath)
        assertEquals("Gamertag,GameDisplayPicRaw,Gamerscore", req.url.parameters["settings"])
        assertEquals("XBL3.0 x=OLD-UHS;OLD-XSTS", req.headers[HttpHeaders.Authorization])
        assertEquals("3", req.headers["x-xbl-contract-version"])
        assertEquals("es-CO", req.headers[HttpHeaders.AcceptLanguage])
    }

    @Test
    fun toleratesMissingSettings() = runTest {
        val c = connector(Store(valid, mutableListOf())) {
            HttpStatusCode.OK to """{"profileUsers":[{"id":"7","settings":[{"id":"Gamertag","value":"Solo"}],"extra":1}]}"""
        }
        val a = c.fetchProfile()
        assertEquals("Solo", a.username)
        assertNull(a.avatarUrl)
        assertEquals(emptyMap(), a.nativeStats)
    }

    @Test
    fun expiredXstsRenewsChainAndSavesBeforeCall() = runTest {
        val log = mutableListOf<String>()
        val store = Store(valid.copy(xstsExpiresAt = 1_030_000), log)
        connector(store).fetchProfile()
        assertEquals(listOf("user", "xsts", "save", goodApi), log)
        assertEquals("XSTS-SECRETO", store.tokens?.xsts)
        assertEquals("OLD-REFRESH", store.tokens?.refreshToken)
    }

    @Test
    fun missingXstsRenewsChain() = runTest {
        val log = mutableListOf<String>()
        val store = Store(valid.copy(userToken = null, xsts = null, xstsExpiresAt = 0, userHash = null, xuid = null), log)
        assertEquals("Jugador", connector(store).fetchProfile().username)
        assertEquals(listOf("user", "xsts", "save", goodApi), log)
    }

    @Test
    fun expiredAccessRefreshesThenXsts() = runTest {
        val log = mutableListOf<String>()
        val store = Store(valid.copy(accessExpiresAt = 1_030_000, xstsExpiresAt = 1_030_000), log)
        connector(store).fetchProfile()
        // el refresh token rotado se guarda antes de seguir la cadena
        assertEquals(listOf("refresh", "save", "user", "xsts", "save", goodApi), log)
        assertEquals("ACCESS-SECRETO", store.tokens?.accessToken)
        assertEquals("REFRESH-SECRETO", store.tokens?.refreshToken)
    }

    @Test
    fun retriesOnceOn401() = runTest {
        val log = mutableListOf<String>()
        val store = Store(valid, log)
        var first = true
        val c = connector(store) { req ->
            if (req.url.host == "profile.xboxlive.com" && first) {
                first = false
                HttpStatusCode.Unauthorized to ""
            } else {
                ok(req)
            }
        }
        assertEquals("Jugador", c.fetchProfile().username)
        assertEquals(listOf("api:XBL3.0 x=OLD-UHS;OLD-XSTS", "user", "xsts", "save", goodApi), log)

        val store2 = Store(valid, mutableListOf())
        val c2 = connector(store2) { req -> if (req.url.host == "profile.xboxlive.com") HttpStatusCode.Unauthorized to "" else ok(req) }
        val e = assertFailsWith<ConnectorError.Unauthorized> { c2.fetchProfile() }
        assertEquals(XBOX_SESSION_EXPIRED_MESSAGE, e.message)
        assertEquals(2, store2.log.count { it.startsWith("api:") })
        assertEquals(1, store2.log.count { it == "xsts" })
    }

    @Test
    fun retryOn401RefreshesAccessWhenExpired() = runTest {
        val log = mutableListOf<String>()
        val store = Store(valid.copy(accessExpiresAt = 1_030_000), log)
        var first = true
        val c = connector(store) { req ->
            if (req.url.host == "profile.xboxlive.com" && first) {
                first = false
                HttpStatusCode.Unauthorized to ""
            } else {
                ok(req)
            }
        }
        c.fetchProfile()
        assertEquals(listOf("api:XBL3.0 x=OLD-UHS;OLD-XSTS", "refresh", "save", "user", "xsts", "save", goodApi), log)
    }

    @Test
    fun rejectedUserTokenRefreshesAccessOnceAndRedoesChain() = runTest {
        // El access token aun es valido por reloj pero Microsoft ya no lo acepta (400 en el user token).
        val log = mutableListOf<String>()
        val store = Store(valid.copy(xstsExpiresAt = 1_030_000), log)
        var userCalls = 0
        val c = connector(store) { req ->
            if (req.url.host == "user.auth.xboxlive.com" && userCalls++ == 0) HttpStatusCode.BadRequest to "" else ok(req)
        }
        assertEquals("Jugador", c.fetchProfile().username)
        assertEquals(listOf("user", "refresh", "save", "user", "xsts", "save", goodApi), log)
        assertEquals("ACCESS-SECRETO", store.tokens?.accessToken)
        assertEquals("XSTS-SECRETO", store.tokens?.xsts)
    }

    @Test
    fun userTokenRejectedAgainAfterRefreshIsSessionExpired() = runTest {
        for (status in listOf(HttpStatusCode.BadRequest, HttpStatusCode.Unauthorized, HttpStatusCode.Forbidden)) {
            val log = mutableListOf<String>()
            val store = Store(valid.copy(xstsExpiresAt = 1_030_000), log)
            val c = connector(store) { req -> if (req.url.host == "user.auth.xboxlive.com") status to "" else ok(req) }
            val e = assertFailsWith<ConnectorError.Unauthorized> { c.fetchProfile() }
            assertEquals(XBOX_SESSION_EXPIRED_MESSAGE, e.message)
            assertEquals(listOf("user", "refresh", "save", "user"), log, status.toString())
        }
        // Si el access token ya se renovo en esta misma renovacion, no se renueva otra vez.
        val log = mutableListOf<String>()
        val store = Store(valid.copy(accessExpiresAt = 1_030_000, xstsExpiresAt = 1_030_000), log)
        val c = connector(store) { req -> if (req.url.host == "user.auth.xboxlive.com") HttpStatusCode.BadRequest to "" else ok(req) }
        assertFailsWith<ConnectorError.Unauthorized> { c.fetchProfile() }
        assertEquals(listOf("refresh", "save", "user"), log)
    }

    @Test
    fun revokedRefreshIsSessionExpired() = runTest {
        val store = Store(valid.copy(accessExpiresAt = 1_030_000, xstsExpiresAt = 1_030_000), mutableListOf())
        val c = connector(store) { req ->
            if (req.url.host == "login.live.com") HttpStatusCode.BadRequest to """{"error":"invalid_grant"}""" else ok(req)
        }
        val e = assertFailsWith<ConnectorError.Unauthorized> { c.fetchProfile() }
        assertEquals(XBOX_SESSION_EXPIRED_MESSAGE, e.message)
        assertEquals(emptyList(), store.log.filter { it.startsWith("api:") })
    }

    @Test
    fun missingOrUnreadableTokensIsSessionExpired() = runTest {
        val store = Store(null, mutableListOf())
        val e = assertFailsWith<ConnectorError.Unauthorized> { connector(store).fetchProfile() }
        assertEquals(XBOX_SESSION_EXPIRED_MESSAGE, e.message)
        assertEquals(emptyList(), store.log)
        val throwing = object : XboxTokenStore {
            override suspend fun load(): XboxTokens? = throw IllegalStateException("OLD-REFRESH")
            override suspend fun save(tokens: XboxTokens) = Unit
        }
        val engine = MockEngine { respond("", HttpStatusCode.OK) }
        val e2 = assertFailsWith<ConnectorError.Unauthorized> { XboxConnector(HttpClient(engine), throwing, clock).fetchProfile() }
        assertEquals(XBOX_SESSION_EXPIRED_MESSAGE, e2.message)
    }

    @Test
    fun saveFailureIsUnauthorizedNotSwallowed() = runTest {
        val log = mutableListOf<String>()
        val store = Store(valid.copy(xstsExpiresAt = 1_030_000), log, failSave = true)
        val e = assertFailsWith<ConnectorError.Unauthorized> { connector(store).fetchProfile() }
        assertEquals(XBOX_SESSION_SAVE_MESSAGE, e.message)
        assertEquals("No se pudo guardar la sesión de Xbox. Vuelve a vincular Xbox.", e.message)
        assertEquals(emptyList(), log.filter { it.startsWith("api:") })
    }

    @Test
    fun cancellationWhileSavingIsNotTurnedIntoUnauthorized() = runTest {
        val store = object : XboxTokenStore {
            override suspend fun load(): XboxTokens? = valid.copy(xstsExpiresAt = 1_030_000)
            override suspend fun save(tokens: XboxTokens) = throw kotlin.coroutines.cancellation.CancellationException("cancelado")
        }
        val engine = MockEngine { req ->
            val (status, body) = ok(req)
            respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        assertFailsWith<kotlin.coroutines.cancellation.CancellationException> {
            XboxConnector(HttpClient(engine), store, clock).fetchProfile()
        }
    }

    @Test
    fun forbiddenIsPrivate() = runTest {
        val c = connector(Store(valid, mutableListOf())) { HttpStatusCode.Forbidden to """{"code":1,"description":"x"}""" }
        val e = assertFailsWith<ConnectorError.Unauthorized> { c.fetchProfile() }
        assertEquals(XBOX_PRIVATE_MESSAGE, e.message)
        assertEquals("Xbox no permite ver tus logros. Revisa la privacidad de tu cuenta en xbox.com.", e.message)
    }

    @Test
    fun rateLimitedAndOtherErrors() = runTest {
        val c = connector(Store(valid, mutableListOf())) { HttpStatusCode.TooManyRequests to "" }
        assertFailsWith<ConnectorError.RateLimited> { c.fetchProfile() }
        val c2 = connector(Store(valid, mutableListOf())) { HttpStatusCode.InternalServerError to "" }
        val e = assertFailsWith<ConnectorError.Unexpected> { c2.fetchProfile() }
        assertEquals("Xbox respondió HTTP 500", e.message)
    }

    @Test
    fun tokensNeverInUrlsOrMessages() = runTest {
        val urls = mutableListOf<String>()
        val store = Store(valid.copy(accessExpiresAt = 1_030_000, xstsExpiresAt = 1_030_000), mutableListOf())
        connector(store, urls = urls).fetchProfile()
        val secrets = listOf("OLD-ACCESS", "OLD-REFRESH", "OLD-XSTS", "OLD-USER", "ACCESS-SECRETO", "REFRESH-SECRETO", "XSTS-SECRETO", "USER-TOKEN-SECRETO")
        urls.forEach { u -> secrets.forEach { assertFalse(u.contains(it), u) } }

        val bad = connector(Store(valid, mutableListOf())) { HttpStatusCode.Forbidden to "OLD-XSTS" }
        val e = assertFailsWith<ConnectorError.Unauthorized> { bad.fetchProfile() }
        secrets.forEach { assertFalse(e.toString().contains(it)) }
        val bad2 = connector(Store(valid, mutableListOf())) { HttpStatusCode.BadGateway to "OLD-XSTS" }
        val e2 = assertFailsWith<ConnectorError.Unexpected> { bad2.fetchProfile() }
        secrets.forEach { assertFalse(e2.toString().contains(it)) }
        val bad3 = connector(Store(valid.copy(xstsExpiresAt = 1_030_000), mutableListOf(), failSave = true))
        val e3 = assertFailsWith<ConnectorError.Unauthorized> { bad3.fetchProfile() }
        secrets.forEach { assertFalse(e3.toString().contains(it)) }
    }
}
