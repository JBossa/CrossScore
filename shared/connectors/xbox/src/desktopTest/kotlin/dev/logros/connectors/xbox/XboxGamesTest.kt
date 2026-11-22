package dev.logros.connectors.xbox

import dev.logros.core.connector.ConnectorError
import dev.logros.core.model.BASE_GROUP_ID
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.UNKNOWN_UNLOCK_TIME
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
import kotlin.time.Instant

class XboxGamesTest {
    private fun fixture(name: String): String =
        checkNotNull(this::class.java.getResource("/xbox/$name")) { "falta $name" }.readText()

    private val clock = object : Clock {
        override fun now(): Instant = Instant.fromEpochMilliseconds(1_000_000)
    }

    private class Store(var tokens: XboxTokens?) : XboxTokenStore {
        override suspend fun load(): XboxTokens? = tokens
        override suspend fun save(tokens: XboxTokens) {
            this.tokens = tokens
        }
    }

    private val valid = XboxTokens("R", "A", 1_000_000 + 3_600_000, "U", "X", 1_000_000 + 50_000_000, "UHS", "2533274800000000")

    private fun connector(
        seen: MutableList<HttpRequestData> = mutableListOf(),
        handler: (HttpRequestData) -> Pair<HttpStatusCode, String>,
    ): XboxConnector {
        val engine = MockEngine { req ->
            seen += req
            val (status, body) = handler(req)
            respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        return XboxConnector(HttpClient(engine), Store(valid), clock)
    }

    private val ok = HttpStatusCode.OK

    private fun routes(req: HttpRequestData): Pair<HttpStatusCode, String> {
        val url = req.url.toString()
        val contract = req.headers["x-xbl-contract-version"]
        return when {
            "titlehistory" in url -> ok to fixture("title_history.json")
            "titleachievements" in url -> ok to fixture("achievements_360_all.json")
            "titleId=1161889999" in url -> ok to fixture("achievements_360_earned.json")
            "continuationToken=3" in url -> ok to fixture("achievements_modern_2.json")
            "achievements?titleId=2030093255" in url && contract == "2" -> ok to fixture("achievements_modern.json")
            else -> HttpStatusCode.NotFound to ""
        }
    }

    @Test
    fun onlyGamesWithAchievements() = runTest {
        val games = connector(handler = ::routes).fetchGames()
        assertEquals(listOf("2030093255", "568218779", "1161889999"), games.map { it.game.key.externalId })
        assertTrue(games.all { it.game.key.platform == Platform.XBOX })
    }

    @Test
    fun mapsSummaryWithDevicesAndCounts() = runTest {
        val seen = mutableListOf<HttpRequestData>()
        val games = connector(seen) { routes(it) }.fetchGames().associateBy { it.game.key.externalId }
        val forza = games.getValue("2030093255")
        assertEquals("Forza Horizon 5", forza.game.title)
        assertEquals("PC, Xbox One, Xbox Series X|S", forza.game.subPlatform)
        assertEquals(0, forza.earned)
        assertEquals(164, forza.total)
        assertEquals(Instant.parse("2026-07-09T03:23:58.7464639Z"), forza.lastActivityAt)
        assertEquals(forza.lastActivityAt, forza.game.lastPlayedAt)
        assertEquals(forza.game.coverUrl, forza.game.iconUrl)
        assertTrue(forza.game.coverUrl!!.startsWith("http"))
        // R7: titlehub da total 0 aunque haya logros ganados: earned conocido, total desconocido.
        val re5 = games.getValue("568218779")
        assertEquals(4, re5.earned)
        assertNull(re5.total)
        val dante = games.getValue("1161889999")
        assertEquals(20, dante.earned)
        assertEquals(54, dante.total)
        assertEquals("Xbox 360, Xbox One, Xbox Series X|S", dante.game.subPlatform)
        val req = seen.single()
        assertEquals("2", req.headers["x-xbl-contract-version"])
        assertEquals("XboxApp", req.headers["x-xbl-client-name"])
        assertEquals("UWA", req.headers["x-xbl-client-type"])
        assertEquals("39.39.22001.0", req.headers["x-xbl-client-version"])
        assertEquals("es-CO", req.headers[HttpHeaders.AcceptLanguage])
        assertTrue(req.url.toString().contains("maxItems=1000"))
    }

    @Test
    fun deviceNamesTranslateAndDedupe() {
        assertEquals("PC, Móvil", xboxDeviceNames(listOf("Win32", "PC", "iOS", "Android", "Mobile")))
        assertNull(xboxDeviceNames(emptyList()))
    }

    @Test
    fun modernDetailWithGamerscoreHiddenAndUnlocks() = runTest {
        val c = connector(handler = ::routes)
        c.fetchGames()
        val d = c.fetchGameDetail(GameKey(Platform.XBOX, "2030093255"))
        assertEquals(1, d.groups.size)
        assertEquals(BASE_GROUP_ID, d.groups[0].groupId)
        assertEquals("Logros", d.groups[0].name)
        assertTrue(d.groups[0].isBase)
        assertEquals(listOf("1", "2", "3", "4"), d.achievements.map { it.key.externalId })
        val a1 = d.achievements[0]
        assertEquals("Manos de hierro", a1.name)
        assertEquals("Funde un lingote de hierro.", a1.description)
        assertEquals(15, a1.points)
        assertNull(a1.tier)
        assertNull(a1.globalRarityPercent)
        assertTrue(a1.iconUrl!!.startsWith("https://images-eds-ssl.xboxlive.com/"))
        assertFalse(a1.hidden)
        assertTrue(d.achievements[1].hidden)
        assertEquals(listOf(0, 1, 2, 3), d.achievements.map { it.displayOrder })
        assertEquals(Instant.parse("2025-03-01T18:22:10.123Z"), d.unlocks.first { it.achievement.externalId == "1" }.unlockedAt)
        assertFalse(d.unlocks.any { it.achievement.externalId == "2" })
    }

    @Test
    fun zeroDateUsesUnknownUnlockTime() = runTest {
        val c = connector(handler = ::routes)
        c.fetchGames()
        val d = c.fetchGameDetail(GameKey(Platform.XBOX, "2030093255"))
        assertEquals(UNKNOWN_UNLOCK_TIME, d.unlocks.first { it.achievement.externalId == "3" }.unlockedAt)
    }

    @Test
    fun followsContinuationToken() = runTest {
        val urls = mutableListOf<String>()
        val c = connector { req ->
            urls += req.url.toString()
            routes(req)
        }
        c.fetchGames()
        urls.clear()
        c.fetchGameDetail(GameKey(Platform.XBOX, "2030093255"))
        assertEquals(2, urls.size)
        assertTrue(urls[1].contains("continuationToken=3"))
    }

    @Test
    fun repeatedContinuationStops() = runTest {
        var calls = 0
        val c = connector { req ->
            if ("titlehistory" in req.url.toString()) routes(req) else {
                calls++
                ok to fixture("achievements_modern.json") // siempre trae token "3"
            }
        }
        c.fetchGames()
        val d = c.fetchGameDetail(GameKey(Platform.XBOX, "2030093255"))
        assertEquals(2, calls)
        // la pagina repetida no duplica logros
        assertEquals(listOf("1", "2", "3"), d.achievements.map { it.key.externalId })
    }

    private fun page360(ids: List<Int>, token: String?): String {
        val items = ids.joinToString(",") {
            """{"id":$it,"name":"Logro $it","gamerscore":5,"isSecret":false,"timeUnlocked":"2023-07-29T02:10:55.5700000Z"}"""
        }
        val t = if (token == null) "null" else "\"$token\""
        return """{"achievements":[$items],"pagingInfo":{"continuationToken":$t,"totalRecords":4}}"""
    }

    @Test
    fun xbox360ListsFollowPagingWithMaxItems() = runTest {
        val urls = mutableListOf<String>()
        val c = connector { req ->
            val url = req.url.toString()
            if ("titlehistory" in url) return@connector routes(req)
            urls += url
            val next = "continuationToken" in url
            when {
                "titleachievements" in url && !next -> ok to page360(listOf(1, 2), "a+b/=")
                "titleachievements" in url -> ok to page360(listOf(8, 9), null)
                !next -> ok to page360(listOf(1), "E2")
                else -> ok to page360(listOf(8), null)
            }
        }
        c.fetchGames()
        val d = c.fetchGameDetail(GameKey(Platform.XBOX, "1161889999"))
        assertEquals(listOf("1", "2", "8", "9"), d.achievements.map { it.key.externalId })
        assertEquals(setOf("1", "8"), d.unlocks.map { it.achievement.externalId }.toSet())
        assertEquals(4, urls.size)
        assertTrue(urls.all { "maxItems=1000" in it }, urls.toString())
        assertTrue(urls[1].contains("continuationToken=a%2Bb%2F%3D"), urls[1])
        assertTrue(urls[3].contains("continuationToken=E2"), urls[3])
    }

    @Test
    fun xbox360RepeatedTokenStopsWithoutDuplicates() = runTest {
        var calls = 0
        val c = connector { req ->
            if ("titlehistory" in req.url.toString()) routes(req) else {
                calls++
                ok to page360(listOf(1, 2), "siempre")
            }
        }
        c.fetchGames()
        val d = c.fetchGameDetail(GameKey(Platform.XBOX, "1161889999"))
        assertEquals(4, calls)
        assertEquals(listOf("1", "2"), d.achievements.map { it.key.externalId })
        assertEquals(2, d.unlocks.size)
    }

    @Test
    fun xbox360DetailJoinsAllAndEarned() = runTest {
        val seen = mutableListOf<HttpRequestData>()
        val c = connector(seen) { routes(it) }
        c.fetchGames()
        seen.clear()
        val d = c.fetchGameDetail(GameKey(Platform.XBOX, "1161889999"))
        assertEquals(listOf("1", "2", "8", "9"), d.achievements.map { it.key.externalId })
        assertTrue(seen.all { it.headers["x-xbl-contract-version"] == "1" })
        assertEquals(2, seen.size)
        assertNull(d.achievements[0].iconUrl)
        assertEquals(5, d.achievements[0].points)
        assertEquals("Slaughter at Acre", d.achievements[0].name)
        assertEquals(setOf("1", "2"), d.unlocks.map { it.achievement.externalId }.toSet())
        assertEquals(Instant.parse("2023-07-29T02:10:55.57Z"), d.unlocks.first { it.achievement.externalId == "2" }.unlockedAt)
        // los bloqueados no se desbloquean aunque la lista "todos" traiga timeUnlocked
        assertEquals(2, d.unlocks.size)
        assertEquals(listOf(0, 1, 2, 3), d.achievements.map { it.displayOrder })
    }

    @Test
    fun unknownTitleIsUnexpected() = runTest {
        val c = connector(handler = ::routes)
        c.fetchGames()
        val e = assertFailsWith<ConnectorError.Unexpected> { c.fetchGameDetail(GameKey(Platform.XBOX, "42")) }
        assertEquals("Xbox: juego sin datos", e.message)
    }

    @Test
    fun rateLimitPropagates() = runTest {
        val c = connector { req ->
            if ("titlehistory" in req.url.toString()) routes(req) else HttpStatusCode.TooManyRequests to ""
        }
        c.fetchGames()
        assertFailsWith<ConnectorError.RateLimited> { c.fetchGameDetail(GameKey(Platform.XBOX, "2030093255")) }
    }

    @Test
    fun serverErrorIsNotEmptyDetail() = runTest {
        val c = connector { req ->
            if ("titlehistory" in req.url.toString()) routes(req) else HttpStatusCode.InternalServerError to "boom"
        }
        c.fetchGames()
        assertFailsWith<ConnectorError.Unexpected> { c.fetchGameDetail(GameKey(Platform.XBOX, "2030093255")) }
        assertFailsWith<ConnectorError.Unexpected> { c.fetchGameDetail(GameKey(Platform.XBOX, "1161889999")) }
    }

    @Test
    fun malformedDetailIsUnexpected() = runTest {
        val c = connector { req ->
            if ("titlehistory" in req.url.toString()) routes(req) else ok to "no es json"
        }
        c.fetchGames()
        assertFailsWith<ConnectorError.Unexpected> { c.fetchGameDetail(GameKey(Platform.XBOX, "2030093255")) }
    }
}
