package dev.logros.connectors.psn

import dev.logros.core.connector.ConnectorError
import dev.logros.core.model.BASE_GROUP_ID
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.Tier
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

class PsnGamesTest {
    private fun fixture(name: String): String =
        checkNotNull(this::class.java.getResource("/psn/$name")) { "falta $name" }.readText()

    private val clock = object : Clock {
        override fun now(): Instant = Instant.fromEpochMilliseconds(1_000_000)
    }

    private class Store(var tokens: PsnTokens?) : PsnTokenStore {
        override suspend fun load(): PsnTokens? = tokens
        override suspend fun save(tokens: PsnTokens) { this.tokens = tokens }
    }

    private val tokens = PsnTokens("ACCESS", 1_000_000 + 3_600_000, "REFRESH", 1_000_000 + 99_000_000)
    private val astro = GameKey(Platform.PSN, "NPWR22810_00")
    private val bloodborne = GameKey(Platform.PSN, "NPWR10000_00")

    private fun isUserPath(req: HttpRequestData) = req.url.encodedPath.contains("/users/me/npCommunicationIds/")

    private fun defaultHandler(req: HttpRequestData): Pair<HttpStatusCode, String> {
        val path = req.url.encodedPath
        return when {
            path.endsWith("/users/me/trophyTitles") ->
                HttpStatusCode.OK to fixture(if (req.url.parameters["offset"] == "0") "trophy_titles_1.json" else "trophy_titles_2.json")
            path.endsWith("/trophyGroups") -> HttpStatusCode.OK to fixture("title_groups.json")
            isUserPath(req) -> HttpStatusCode.OK to fixture("earned_trophies.json")
            path.endsWith("/trophyGroups/all/trophies") -> HttpStatusCode.OK to fixture("title_trophies.json")
            else -> HttpStatusCode.NotFound to ""
        }
    }

    private fun connector(
        urls: MutableList<HttpRequestData> = mutableListOf(),
        handler: (HttpRequestData) -> Pair<HttpStatusCode, String> = ::defaultHandler,
    ): PsnConnector {
        val engine = MockEngine { req ->
            urls += req
            val (s, b) = handler(req)
            respond(b, s, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        return PsnConnector(HttpClient(engine), Store(tokens), clock)
    }

    @Test
    fun paginatesTitles() = runTest {
        val seen = mutableListOf<HttpRequestData>()
        val games = connector(seen).fetchGames()
        assertEquals(2, games.size)
        assertEquals(listOf("0", "1"), seen.map { it.url.parameters["offset"] })
        assertTrue(seen.all { it.url.parameters["limit"] == "800" })
        val a = games[0]
        assertEquals(astro, a.game.key)
        assertEquals("Astro Bot", a.game.title)
        assertEquals("https://image.api.playstation.com/astro.png", a.game.coverUrl)
        assertEquals("https://image.api.playstation.com/astro.png", a.game.iconUrl)
        assertEquals("PS5", a.game.subPlatform)
        assertEquals(24, a.earned)
        assertEquals(52, a.total)
        assertEquals(Instant.parse("2025-03-14T21:07:44Z"), a.lastActivityAt)
        assertEquals(a.lastActivityAt, a.game.lastPlayedAt)
        assertNull(a.raAward)
        assertNull(a.game.playtimeMinutes)
        assertEquals("es-419", seen[0].headers[HttpHeaders.AcceptLanguage])
    }

    @Test
    fun multiPlatformStringKept() = runTest {
        val games = connector().fetchGames()
        assertEquals("PS4,PS5", games[1].game.subPlatform)
    }

    @Test
    fun ps5UsesTrophy2AndPs4UsesTrophy() = runTest {
        val seen = mutableListOf<HttpRequestData>()
        val c = connector(seen)
        c.fetchGames()
        seen.clear()
        c.fetchGameDetail(astro)
        c.fetchGameDetail(bloodborne)
        assertEquals(6, seen.size)
        assertTrue(seen.take(3).all { it.url.parameters["npServiceName"] == "trophy2" })
        assertTrue(seen.drop(3).all { it.url.parameters["npServiceName"] == "trophy" })
        assertTrue(seen.all { it.headers[HttpHeaders.AcceptLanguage] == "es-419" })
    }

    @Test
    fun splitsBaseAndDlcGroups() = runTest {
        val c = connector()
        c.fetchGames()
        val d = c.fetchGameDetail(astro)
        assertEquals("Astro Bot", d.game.title)
        assertEquals(listOf(BASE_GROUP_ID, "001", "002"), d.groups.map { it.groupId })
        assertEquals(listOf(true, false, false), d.groups.map { it.isBase })
        assertEquals("Juego base", d.groups[0].name)
        assertEquals("Pack de Desafíos", d.groups[1].name)
        val byGroup = d.achievements.groupBy { it.groupId }.mapValues { e -> e.value.map { it.key.externalId } }
        assertEquals(listOf("0", "1", "2"), byGroup[BASE_GROUP_ID])
        assertEquals(listOf("3"), byGroup["001"])
        assertEquals(listOf("4"), byGroup["002"])
        assertEquals(setOf("1", "3", "4"), d.unlocks.map { it.achievement.externalId }.toSet())
    }

    @Test
    fun mapsTiersRarityHiddenAndUnlockTimes() = runTest {
        val c = connector()
        c.fetchGames()
        val d = c.fetchGameDetail(astro)
        val a = d.achievements.associateBy { it.key.externalId }
        assertEquals(Tier.PLATINUM, a.getValue("0").tier)
        assertEquals(Tier.BRONZE, a.getValue("1").tier)
        assertEquals(Tier.SILVER, a.getValue("2").tier)
        assertEquals(Tier.GOLD, a.getValue("4").tier)
        assertNull(a.getValue("0").points)
        assertEquals(3.2, a.getValue("0").globalRarityPercent)
        assertEquals(85.4, a.getValue("1").globalRarityPercent)
        assertEquals(12.0, a.getValue("2").globalRarityPercent)
        assertTrue(a.getValue("2").hidden)
        assertFalse(a.getValue("1").hidden)
        assertEquals("", a.getValue("2").description)
        assertEquals("Empieza", a.getValue("1").description)
        assertEquals("https://x/1.png", a.getValue("1").iconUrl)
        assertEquals(1, a.getValue("1").displayOrder)
        assertEquals(astro, a.getValue("1").key.game)
        val u = d.unlocks.associateBy { it.achievement.externalId }
        assertEquals(Instant.parse("2025-03-01T18:22:10Z"), u.getValue("1").unlockedAt)
        assertNull(u.getValue("1").hardcoreAt)
        assertEquals(Instant.parse("2025-03-05T10:00:00Z"), u.getValue("4").unlockedAt)
    }

    @Test
    fun earnedWithoutDateUsesUnknownUnlockTime() = runTest {
        val c = connector()
        c.fetchGames()
        val u = c.fetchGameDetail(astro).unlocks.first { it.achievement.externalId == "3" }
        assertEquals(UNKNOWN_UNLOCK_TIME, u.unlockedAt)
    }

    @Test
    fun emptyOrMissingGroupsFallBackToSingleBaseGroup() = runTest {
        val empty = connector { req ->
            if (req.url.encodedPath.endsWith("/trophyGroups")) HttpStatusCode.OK to """{"trophyGroups":[]}""" else defaultHandler(req)
        }
        empty.fetchGames()
        val d = empty.fetchGameDetail(astro)
        assertEquals(1, d.groups.size)
        assertEquals(BASE_GROUP_ID, d.groups[0].groupId)
        assertTrue(d.groups[0].isBase)
        assertEquals(5, d.achievements.size)
        assertTrue(d.achievements.all { it.groupId == BASE_GROUP_ID })
        assertEquals(3, d.unlocks.size)

        val notFound = connector { req ->
            if (req.url.encodedPath.endsWith("/trophyGroups")) HttpStatusCode.NotFound to "" else defaultHandler(req)
        }
        notFound.fetchGames()
        assertEquals(1, notFound.fetchGameDetail(astro).groups.size)
    }

    @Test
    fun groupsServerErrorOrBadBodyIsUnexpectedNotFlattened() = runTest {
        val c = connector { req ->
            if (req.url.encodedPath.endsWith("/trophyGroups")) HttpStatusCode.InternalServerError to "" else defaultHandler(req)
        }
        c.fetchGames()
        assertFailsWith<ConnectorError.Unexpected> { c.fetchGameDetail(astro) }
        val bad = connector { req ->
            if (req.url.encodedPath.endsWith("/trophyGroups")) HttpStatusCode.OK to "no es json" else defaultHandler(req)
        }
        bad.fetchGames()
        assertFailsWith<ConnectorError.Unexpected> { bad.fetchGameDetail(astro) }
    }

    @Test
    fun failedTokenSaveDuringDetailIsUnauthorized() = runTest {
        val store = object : PsnTokenStore {
            var current = tokens
            var failSave = false
            override suspend fun load(): PsnTokens = current
            override suspend fun save(tokens: PsnTokens) {
                if (failSave) throw IllegalStateException("disco lleno REFRESH-TOKEN-1")
                current = tokens
            }
        }
        val engine = MockEngine { req ->
            val (s, b) = if (req.url.encodedPath.endsWith("/token")) HttpStatusCode.OK to fixture("tokens.json") else defaultHandler(req)
            respond(b, s, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val c = PsnConnector(HttpClient(engine), store, clock)
        c.fetchGames()
        store.current = PsnTokens("OLD-ACCESS", 1_030_000, "OLD-REFRESH", 99_000_000)
        store.failSave = true
        val e = assertFailsWith<ConnectorError.Unauthorized> { c.fetchGameDetail(astro) }
        assertEquals(PSN_SESSION_SAVE_MESSAGE, e.message)
        listOf("OLD-ACCESS", "OLD-REFRESH", "ACCESS-TOKEN-1", "REFRESH-TOKEN-1").forEach {
            assertFalse(e.toString().contains(it))
        }
    }

    @Test
    fun groupsRateLimitAndUnauthorizedPropagate() = runTest {
        val c = connector { req ->
            if (req.url.encodedPath.endsWith("/trophyGroups")) HttpStatusCode.TooManyRequests to "" else defaultHandler(req)
        }
        c.fetchGames()
        assertFailsWith<ConnectorError.RateLimited> { c.fetchGameDetail(astro) }
        val c2 = connector { req ->
            if (req.url.encodedPath.endsWith("/trophyGroups")) HttpStatusCode.Forbidden to "" else defaultHandler(req)
        }
        c2.fetchGames()
        assertFailsWith<ConnectorError.Unauthorized> { c2.fetchGameDetail(astro) }
    }

    @Test
    fun rateLimitOnDetailPropagates() = runTest {
        val c = connector { req -> if (isUserPath(req)) HttpStatusCode.TooManyRequests to "" else defaultHandler(req) }
        c.fetchGames()
        assertFailsWith<ConnectorError.RateLimited> { c.fetchGameDetail(astro) }
        val c2 = connector { req ->
            if (req.url.encodedPath.endsWith("/trophyGroups/all/trophies") && !isUserPath(req)) {
                HttpStatusCode.TooManyRequests to ""
            } else {
                defaultHandler(req)
            }
        }
        c2.fetchGames()
        assertFailsWith<ConnectorError.RateLimited> { c2.fetchGameDetail(astro) }
    }

    @Test
    fun unknownTitleIsUnexpected() = runTest {
        val c = connector()
        val e = assertFailsWith<ConnectorError.Unexpected> { c.fetchGameDetail(astro) }
        assertEquals("PSN: juego sin datos de servicio", e.message)
        c.fetchGames()
        val e2 = assertFailsWith<ConnectorError.Unexpected> { c.fetchGameDetail(GameKey(Platform.PSN, "NOPE")) }
        assertEquals("PSN: juego sin datos de servicio", e2.message)
    }

    @Test
    fun followsNextOffsetOnTrophies() = runTest {
        val c = connector { req ->
            if (req.url.encodedPath.endsWith("/trophyGroups/all/trophies") && !isUserPath(req)) {
                if (req.url.parameters["offset"] == null) {
                    HttpStatusCode.OK to """{"trophies":[{"trophyId":0,"trophyType":"gold","trophyName":"A","trophyGroupId":"default"}],"nextOffset":1,"totalItemCount":2}"""
                } else {
                    HttpStatusCode.OK to """{"trophies":[{"trophyId":1,"trophyType":"bronze","trophyName":"B","trophyGroupId":"default"}],"totalItemCount":2}"""
                }
            } else {
                defaultHandler(req)
            }
        }
        c.fetchGames()
        val d = c.fetchGameDetail(astro)
        assertEquals(listOf("0", "1"), d.achievements.map { it.key.externalId })
    }
}
