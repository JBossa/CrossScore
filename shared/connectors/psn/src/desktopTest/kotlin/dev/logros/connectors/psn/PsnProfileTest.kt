package dev.logros.connectors.psn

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
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class PsnProfileTest {
    private fun fixture(name: String): String =
        checkNotNull(this::class.java.getResource("/psn/$name")) { "falta $name" }.readText()

    private val clock = object : Clock {
        override fun now(): Instant = Instant.fromEpochMilliseconds(1_000_000)
    }

    private class Store(var tokens: PsnTokens?, val log: MutableList<String>) : PsnTokenStore {
        override suspend fun load(): PsnTokens? = tokens
        override suspend fun save(tokens: PsnTokens) {
            log += "save"
            this.tokens = tokens
        }
    }

    private val validTokens = PsnTokens("OLD-ACCESS", 1_000_000 + 3_600_000, "OLD-REFRESH", 1_000_000 + 99_000_000)

    private fun connector(
        store: Store,
        log: MutableList<String> = store.log,
        urls: MutableList<String> = mutableListOf(),
        handler: (HttpRequestData) -> Pair<HttpStatusCode, String>,
    ): PsnConnector {
        val engine = MockEngine { req ->
            urls += req.url.toString()
            log += if (req.url.encodedPath.endsWith("/token")) "refresh" else "api:${req.headers[HttpHeaders.Authorization]}"
            val (status, body) = handler(req)
            respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        return PsnConnector(HttpClient(engine), store, clock)
    }

    private fun ok(req: HttpRequestData): Pair<HttpStatusCode, String> = when {
        req.url.encodedPath.endsWith("/trophySummary") -> HttpStatusCode.OK to fixture("trophy_summary.json")
        req.url.encodedPath.endsWith("/profiles") -> HttpStatusCode.OK to fixture("profiles.json")
        req.url.encodedPath.endsWith("/token") -> HttpStatusCode.OK to fixture("tokens.json")
        else -> HttpStatusCode.NotFound to ""
    }

    @Test
    fun mapsProfileWithLevelAndTrophyCounts() = runTest {
        val seen = mutableListOf<HttpRequestData>()
        val engine = MockEngine { req ->
            seen += req
            val (s, b) = ok(req)
            respond(b, s)
        }
        val c = PsnConnector(HttpClient(engine), Store(validTokens, mutableListOf()), clock)
        assertEquals(Platform.PSN, c.platform)
        assertEquals(3.seconds, c.detailPacing)
        val a = c.fetchProfile()
        assertEquals(Platform.PSN, a.platform)
        assertEquals("1234567890123456789", a.externalId)
        assertEquals("JBoss", a.username)
        assertEquals("https://img.example/xl.png", a.avatarUrl)
        assertEquals(
            mapOf(
                "level" to "432", "levelProgress" to "56", "tier" to "5",
                "platinum" to "40", "gold" to "200", "silver" to "600", "bronze" to "2000",
            ),
            a.nativeStats,
        )
        assertEquals("/api/trophy/v1/users/me/trophySummary", seen[0].url.encodedPath)
        assertEquals("/api/userProfile/v1/internal/users/1234567890123456789/profiles", seen[1].url.encodedPath)
        assertEquals("Bearer OLD-ACCESS", seen[0].headers[HttpHeaders.Authorization])
        assertEquals("es-419", seen[0].headers[HttpHeaders.AcceptLanguage])
    }

    @Test
    fun refreshesAndSavesBeforeExpiry() = runTest {
        val log = mutableListOf<String>()
        val store = Store(PsnTokens("OLD-ACCESS", 1_030_000, "OLD-REFRESH", 99_000_000), log)
        connector(store, log, handler = ::ok).fetchProfile()
        assertEquals(listOf("refresh", "save", "api:Bearer ACCESS-TOKEN-1", "api:Bearer ACCESS-TOKEN-1"), log)
        assertEquals("REFRESH-TOKEN-1", store.tokens?.refreshToken)
    }

    @Test
    fun retriesOnceOn401() = runTest {
        val log = mutableListOf<String>()
        val store = Store(validTokens, log)
        var first = true
        val c = connector(store, log) { req ->
            if (req.url.encodedPath.endsWith("/trophySummary") && first) {
                first = false
                HttpStatusCode.Unauthorized to ""
            } else {
                ok(req)
            }
        }
        assertEquals("JBoss", c.fetchProfile().username)
        assertEquals(listOf("api:Bearer OLD-ACCESS", "refresh", "save", "api:Bearer ACCESS-TOKEN-1"), log.take(4))

        val store2 = Store(validTokens, mutableListOf())
        val c2 = connector(store2) { req ->
            if (req.url.encodedPath.endsWith("/token")) ok(req) else HttpStatusCode.Unauthorized to ""
        }
        val e = assertFailsWith<ConnectorError.Unauthorized> { c2.fetchProfile() }
        assertEquals(PSN_SESSION_EXPIRED_MESSAGE, e.message)
        assertEquals(2, store2.log.count { it.startsWith("api:") })
        assertEquals(1, store2.log.count { it == "refresh" })
    }

    @Test
    fun missingTokensIsSessionExpired() = runTest {
        val store = Store(null, mutableListOf())
        val e = assertFailsWith<ConnectorError.Unauthorized> { connector(store, handler = ::ok).fetchProfile() }
        assertEquals(PSN_SESSION_EXPIRED_MESSAGE, e.message)
        assertTrue(store.log.isEmpty())
    }

    @Test
    fun forbiddenIsPrivate() = runTest {
        val c = connector(Store(validTokens, mutableListOf())) {
            HttpStatusCode.Forbidden to """{"error":{"referenceId":"x","code":2240526,"message":"Not permitted by access control"}}"""
        }
        val e = assertFailsWith<ConnectorError.Unauthorized> { c.fetchProfile() }
        assertEquals(PSN_PRIVATE_MESSAGE, e.message)
    }

    @Test
    fun otherErrorsAreUnexpectedWithStatus() = runTest {
        val c = connector(Store(validTokens, mutableListOf())) { HttpStatusCode.InternalServerError to "" }
        val e = assertFailsWith<ConnectorError.Unexpected> { c.fetchProfile() }
        assertEquals("PSN respondió HTTP 500", e.message)
    }

    @Test
    fun tokensNeverInUrlsOrMessages() = runTest {
        val urls = mutableListOf<String>()
        val store = Store(PsnTokens("OLD-ACCESS", 1_030_000, "OLD-REFRESH", 99_000_000), mutableListOf())
        connector(store, urls = urls, handler = ::ok).fetchProfile()
        val secrets = listOf("OLD-ACCESS", "OLD-REFRESH", "ACCESS-TOKEN-1", "REFRESH-TOKEN-1")
        urls.forEach { u -> secrets.forEach { assertFalse(u.contains(it), u) } }

        val bad = connector(Store(validTokens, mutableListOf())) { HttpStatusCode.Forbidden to "OLD-ACCESS" }
        val e = assertFailsWith<ConnectorError.Unauthorized> { bad.fetchProfile() }
        secrets.forEach { assertFalse(e.toString().contains(it)) }
        val bad2 = connector(Store(validTokens, mutableListOf())) { HttpStatusCode.BadGateway to "OLD-ACCESS" }
        val e2 = assertFailsWith<ConnectorError.Unexpected> { bad2.fetchProfile() }
        secrets.forEach { assertFalse(e2.toString().contains(it)) }
    }

    @Test
    fun profilesFailureFallsBackToAccountId() = runTest {
        val c = connector(Store(validTokens, mutableListOf())) { req ->
            if (req.url.encodedPath.endsWith("/profiles")) HttpStatusCode.InternalServerError to "" else ok(req)
        }
        val a = c.fetchProfile()
        assertEquals("1234567890123456789", a.username)
        assertNull(a.avatarUrl)
        assertEquals("432", a.nativeStats["level"])
    }

    @Test
    fun profilesUnauthorizedOrRateLimitedPropagate() = runTest {
        val c = connector(Store(validTokens, mutableListOf())) { req ->
            if (req.url.encodedPath.endsWith("/profiles")) HttpStatusCode.Forbidden to "" else ok(req)
        }
        assertFailsWith<ConnectorError.Unauthorized> { c.fetchProfile() }
        val c2 = connector(Store(validTokens, mutableListOf())) { req ->
            if (req.url.encodedPath.endsWith("/profiles")) HttpStatusCode.TooManyRequests to "" else ok(req)
        }
        assertFailsWith<ConnectorError.RateLimited> { c2.fetchProfile() }
    }

    @Test
    fun trophyLevelAndProgressAcceptNumbers() = runTest {
        val c = connector(Store(validTokens, mutableListOf())) { req ->
            if (req.url.encodedPath.endsWith("/trophySummary")) {
                HttpStatusCode.OK to """{"accountId":"42","trophyLevel":7,"progress":"3","tier":1,"earnedTrophies":{"bronze":1}}"""
            } else {
                HttpStatusCode.InternalServerError to ""
            }
        }
        val a = c.fetchProfile()
        assertEquals("7", a.nativeStats["level"])
        assertEquals("3", a.nativeStats["levelProgress"])
        assertEquals("0", a.nativeStats["platinum"])
    }

    @Test
    fun failedTokenSaveDuringProfileIsUnauthorizedNotSwallowed() = runTest {
        val store = object : PsnTokenStore {
            override suspend fun load(): PsnTokens = PsnTokens("OLD-ACCESS", 1_030_000, "OLD-REFRESH", 99_000_000)
            override suspend fun save(tokens: PsnTokens) = throw IllegalStateException("fallo REFRESH-TOKEN-1")
        }
        val engine = MockEngine { req ->
            val (s, b) = ok(req)
            respond(b, s, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val c = PsnConnector(HttpClient(engine), store, clock)
        val e = assertFailsWith<ConnectorError.Unauthorized> { c.fetchProfile() }
        assertEquals(PSN_SESSION_SAVE_MESSAGE, e.message)
        assertFalse(e.toString().contains("TOKEN"))
    }

    @Test
    fun invalidGrantOnRefreshIsSessionExpired() = runTest {
        val expiring = PsnTokens("OLD-ACCESS", 1_030_000, "OLD-REFRESH", 99_000_000)
        val c = connector(Store(expiring, mutableListOf())) { req ->
            if (req.url.encodedPath.endsWith("/token")) HttpStatusCode.BadRequest to """{"error":"invalid_grant"}""" else ok(req)
        }
        assertEquals(PSN_SESSION_EXPIRED_MESSAGE, assertFailsWith<ConnectorError.Unauthorized> { c.fetchProfile() }.message)

        val c2 = connector(Store(validTokens, mutableListOf())) { req ->
            when {
                req.url.encodedPath.endsWith("/token") -> HttpStatusCode.BadRequest to """{"error":"invalid_grant"}"""
                else -> HttpStatusCode.Unauthorized to ""
            }
        }
        assertEquals(PSN_SESSION_EXPIRED_MESSAGE, assertFailsWith<ConnectorError.Unauthorized> { c2.fetchProfile() }.message)
    }
}
