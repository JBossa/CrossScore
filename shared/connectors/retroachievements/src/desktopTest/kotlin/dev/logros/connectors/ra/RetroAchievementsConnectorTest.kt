package dev.logros.connectors.ra

import dev.logros.core.connector.ConnectorError
import dev.logros.core.model.AchievementKey
import dev.logros.core.model.BASE_GROUP_ID
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.RaAwardKind
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.Headers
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
import kotlin.time.Instant

class RetroAchievementsConnectorTest {
    private fun resource(name: String): String =
        checkNotNull(this::class.java.getResource("/ra/$name")) { "falta fixture $name" }.readText()

    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    private fun connector(
        status: HttpStatusCode = HttpStatusCode.OK,
        headers: Headers = jsonHeaders,
        requests: MutableList<String>? = null,
        body: (path: String, offset: String?) -> String = { _, _ -> "{}" },
    ): RetroAchievementsConnector {
        val engine = MockEngine { request ->
            requests?.add(request.url.toString())
            val path = request.url.encodedPath.substringAfterLast('/')
            respond(body(path, request.url.parameters["o"]), status, headers)
        }
        return RetroAchievementsConnector(HttpClient(engine), "Juanbo", "secret-key")
    }

    private fun fixtureConnector(requests: MutableList<String>? = null) =
        connector(requests = requests) { path, offset ->
            when (path) {
                "API_GetUserProfile.php" -> resource("profile.json")
                "API_GetUserCompletionProgress.php" ->
                    if (offset == null || offset == "0") {
                        resource("completion_progress_1.json")
                    } else {
                        resource("completion_progress_2.json")
                    }
                "API_GetUserRecentlyPlayedGames.php" ->
                    if (offset == null || offset == "0") resource("recently_played.json") else "[]"
                "API_GetGameInfoAndUserProgress.php" -> resource("game_progress.json")
                else -> error("ruta inesperada $path")
            }
        }

    @Test
    fun mapsProfile() = runTest {
        val a = fixtureConnector().fetchProfile()
        assertEquals(Platform.RETROACHIEVEMENTS, a.platform)
        assertEquals("Juanbo", a.username)
        assertEquals("00003EMFWR7XB8SDPEHB3K56ZQ", a.externalId)
        assertEquals("https://media.retroachievements.org/UserPic/Juanbo.png", a.avatarUrl)
        assertEquals("12345", a.nativeStats["TotalPoints"])
        assertEquals("678", a.nativeStats["TotalSoftcorePoints"])
    }

    @Test
    fun raProfileUsesUlidAsExternalId() = runTest {
        val a = fixtureConnector().fetchProfile()
        assertEquals("00003EMFWR7XB8SDPEHB3K56ZQ", a.externalId)
    }

    @Test
    fun profileWithoutUlidFallsBackToUsername() = runTest {
        val a = connector { _, _ -> """{"User":"Juanbo","TotalPoints":1}""" }.fetchProfile()
        assertEquals("Juanbo", a.externalId)
    }

    @Test
    fun emptyProfileIsUnauthorized() = runTest {
        assertFailsWith<ConnectorError.Unauthorized> { connector { _, _ -> "{}" }.fetchProfile() }
    }

    @Test
    fun unknownUserIs404WithEmptyArrayAndMapsToUnauthorized() = runTest {
        // Forma real de RA para un usuario inexistente: HTTP 404 con cuerpo `[]`.
        val e = assertFailsWith<ConnectorError.Unauthorized> {
            connector(HttpStatusCode.NotFound) { _, _ -> "[]" }.fetchProfile()
        }
        assertEquals("Usuario o clave de RetroAchievements inválidos", e.message)
    }

    @Test
    fun emptyArrayOrBlankProfileBodyIsUnauthorized() = runTest {
        assertFailsWith<ConnectorError.Unauthorized> { connector { _, _ -> "[]" }.fetchProfile() }
        assertFailsWith<ConnectorError.Unauthorized> { connector { _, _ -> "" }.fetchProfile() }
        assertFailsWith<ConnectorError.Unauthorized> { connector(HttpStatusCode.NotFound) { _, _ -> "" }.fetchProfile() }
    }

    @Test
    fun notFoundOnOtherEndpointsStaysUnexpected() = runTest {
        assertFailsWith<ConnectorError.Unexpected> {
            connector(HttpStatusCode.NotFound) { _, _ -> "[]" }.fetchGames()
        }
    }

    @Test
    fun paginatesCompletionProgress() = runTest {
        val requests = mutableListOf<String>()
        val games = fixtureConnector(requests).fetchGames()
        assertEquals(listOf("1", "2", "3"), games.take(3).map { it.game.key.externalId })
        val completion = requests.filter { "API_GetUserCompletionProgress.php" in it }
        assertEquals(2, completion.size)
        assertTrue(completion.all { "c=500" in it })
        assertTrue("o=2" in completion[1])
        val sonic = games[0]
        assertEquals(12, sonic.earned)
        assertEquals(12, sonic.total)
        assertEquals("Mega Drive", sonic.game.subPlatform)
        assertEquals("https://media.retroachievements.org/Images/085573.png", sonic.game.iconUrl)
        assertEquals(Instant.parse("2024-01-15T18:23:12Z"), sonic.lastActivityAt)
        assertEquals(sonic.lastActivityAt, sonic.game.lastPlayedAt)
        assertNull(games[2].raAward)
        assertNull(games[2].lastActivityAt)
        assertEquals(0, games[2].total)
    }

    @Test
    fun includesPlayedGamesWithZeroUnlocks() = runTest {
        // RA omite de API_GetUserCompletionProgress los juegos sin logros desbloqueados;
        // API_GetUserRecentlyPlayedGames sí los trae (caso real: cuenta con 0 logros).
        val games = fixtureConnector().fetchGames()
        assertEquals(4, games.size)
        val nfs = games.single { it.game.key.externalId == "7788" }
        assertEquals("Need for Speed: Most Wanted - Black Edition", nfs.game.title)
        assertEquals("PlayStation 2", nfs.game.subPlatform)
        assertEquals("https://media.retroachievements.org/Images/115876.png", nfs.game.iconUrl)
        assertEquals(0, nfs.earned)
        assertEquals(131, nfs.total)
        assertEquals(Instant.parse("2025-05-27T18:35:11Z"), nfs.lastActivityAt)
        assertEquals(nfs.lastActivityAt, nfs.game.lastPlayedAt)
        assertNull(nfs.raAward)
    }

    @Test
    fun lastPlayedRaisesActivityOfGamesWithProgress() = runTest {
        val mario = fixtureConnector().fetchGames().single { it.game.key.externalId == "2" }
        // Último logro 2023-06-01 09:00, pero jugado por última vez 2023-06-02 20:00.
        assertEquals(Instant.parse("2023-06-02T20:00:00Z"), mario.lastActivityAt)
        assertEquals(mario.lastActivityAt, mario.game.lastPlayedAt)
        assertEquals(10, mario.earned)
        assertEquals(50, mario.total)
        assertEquals(RaAwardKind.BEATEN_HARDCORE, mario.raAward?.kind)
    }

    @Test
    fun paginatesRecentlyPlayed() = runTest {
        val requests = mutableListOf<String>()
        val fullPage = (1..50).joinToString(",", "[", "]") {
            """{"GameID":${1000 + it},"Title":"G$it","ConsoleName":"NES","LastPlayed":"2024-01-01 00:00:00","NumPossibleAchievements":5,"NumAchieved":0}"""
        }
        val c = connector(requests = requests) { path, offset ->
            when (path) {
                "API_GetUserCompletionProgress.php" -> """{"Count":0,"Total":0,"Results":[]}"""
                "API_GetUserRecentlyPlayedGames.php" -> when (offset) {
                    null, "0" -> fullPage
                    "50" -> """[{"GameID":2000,"Title":"Último","LastPlayed":"2020-01-01 00:00:00"}]"""
                    else -> "[]"
                }
                else -> error("ruta inesperada $path")
            }
        }
        val games = c.fetchGames()
        assertEquals(51, games.size)
        val recent = requests.filter { "API_GetUserRecentlyPlayedGames.php" in it }
        assertEquals(2, recent.size)
        assertTrue(recent.all { "c=50" in it })
        assertTrue("o=50" in recent[1])
    }

    @Test
    fun recentlyPlayedStopsWhenPagesRepeat() = runTest {
        val requests = mutableListOf<String>()
        val fullPage = (1..50).joinToString(",", "[", "]") { """{"GameID":$it,"Title":"G$it"}""" }
        val c = connector(requests = requests) { path, _ ->
            when (path) {
                "API_GetUserCompletionProgress.php" -> """{"Count":0,"Total":0,"Results":[]}"""
                "API_GetUserRecentlyPlayedGames.php" -> fullPage
                else -> error("ruta inesperada $path")
            }
        }
        assertEquals(50, c.fetchGames().size)
        assertEquals(2, requests.count { "API_GetUserRecentlyPlayedGames.php" in it })
    }

    @Test
    fun mapsAwardKinds() = runTest {
        val games = fixtureConnector().fetchGames()
        assertEquals(RaAwardKind.MASTERED, games[0].raAward?.kind)
        assertEquals(Instant.parse("2024-01-15T18:23:12Z"), games[0].raAward?.at)
        assertEquals(RaAwardKind.BEATEN_HARDCORE, games[1].raAward?.kind)
        assertEquals(RaAwardKind.BEATEN_SOFTCORE, mapAwardKind("beaten-softcore"))
        assertEquals(RaAwardKind.COMPLETED, mapAwardKind("completed"))
        assertNull(mapAwardKind("otro"))
    }

    private suspend fun detail() =
        fixtureConnector().fetchGameDetail(GameKey(Platform.RETROACHIEVEMENTS, "1"))

    @Test
    fun unlockUsesEarliestOfSoftcoreAndHardcore() = runTest {
        val d = detail()
        val u = d.unlocks.first { it.achievement.externalId == "101" }
        assertEquals(Instant.parse("2023-01-10T10:00:00Z"), u.unlockedAt)
        assertEquals(Instant.parse("2023-01-15T18:23:12Z"), u.hardcoreAt)
        val soft = d.unlocks.first { it.achievement.externalId == "102" }
        assertNull(soft.hardcoreAt)
        assertEquals(2, d.unlocks.size)
    }

    @Test
    fun datesAreUtc() {
        assertEquals(Instant.parse("2023-01-15T18:23:12Z"), parseRaDate("2023-01-15 18:23:12"))
        assertEquals(Instant.parse("2024-01-15T18:23:12Z"), parseRaDate("2024-01-15T18:23:12+00:00"))
        assertEquals(Instant.parse("2024-01-15T16:23:12Z"), parseRaDate("2024-01-15T18:23:12+02:00"))
        assertNull(parseRaDate(null))
        assertNull(parseRaDate(""))
    }

    @Test
    fun rarityFromDistinctPlayers() = runTest {
        val d = detail()
        assertEquals(12.5, d.achievements.first { it.key.externalId == "101" }.globalRarityPercent)
    }

    @Test
    fun mapsGameDetail() = runTest {
        val d = detail()
        assertEquals(listOf(BASE_GROUP_ID), d.groups.map { it.groupId })
        assertTrue(d.groups.single().isBase)
        assertEquals("Sonic the Hedgehog", d.game.title)
        assertEquals("https://media.retroachievements.org/Images/000001.png", d.game.coverUrl)
        val a = d.achievements.first { it.key.externalId == "101" }
        assertEquals(AchievementKey(GameKey(Platform.RETROACHIEVEMENTS, "1"), "101"), a.key)
        assertEquals("https://media.retroachievements.org/Badge/250336.png", a.iconUrl)
        assertEquals(5, a.points)
        assertNull(a.tier)
        assertFalse(a.hidden)
        assertEquals(BASE_GROUP_ID, a.groupId)
        assertEquals(listOf(1, 2, 3), d.achievements.sortedBy { it.displayOrder }.map { it.displayOrder })
    }

    @Test
    fun zeroDistinctPlayersGivesNullRarity() = runTest {
        val c = connector { _, _ ->
            """{"ID":1,"Title":"X","ConsoleName":"Y","NumDistinctPlayers":0,"Achievements":{"1":{"ID":1,"Title":"a","Description":"d","Points":1,"BadgeName":"1","NumAwarded":0,"DisplayOrder":1}}}"""
        }
        val d = c.fetchGameDetail(GameKey(Platform.RETROACHIEVEMENTS, "1"))
        assertNull(d.achievements.single().globalRarityPercent)
    }

    @Test
    fun unauthorizedOn401() = runTest {
        val e = assertFailsWith<ConnectorError.Unauthorized> {
            connector(HttpStatusCode.Unauthorized).fetchGames()
        }
        assertEquals("Usuario o clave de RetroAchievements inválidos", e.message)
        assertFailsWith<ConnectorError.Unauthorized> { connector(HttpStatusCode.Forbidden).fetchProfile() }
    }

    @Test
    fun rateLimitedOn429ReadsRetryAfter() = runTest {
        val c = connector(HttpStatusCode.TooManyRequests, headersOf(HttpHeaders.RetryAfter, "30"))
        val e = assertFailsWith<ConnectorError.RateLimited> { c.fetchGames() }
        assertEquals(30L, e.retryAfterSeconds)
    }

    @Test
    fun unexpectedErrorDoesNotLeakKey() = runTest {
        val e = assertFailsWith<ConnectorError.Unexpected> {
            connector(HttpStatusCode.InternalServerError).fetchProfile()
        }
        assertFalse("secret-key" in e.message.orEmpty())
        val bad = assertFailsWith<ConnectorError.Unexpected> {
            connector { _, _ -> "no es json" }.fetchGames()
        }
        assertFalse("secret-key" in bad.message.orEmpty())
    }

    @Test
    fun ioFailureMapsToNetwork() = runTest {
        val engine = MockEngine { throw java.io.IOException("boom") }
        val c = RetroAchievementsConnector(HttpClient(engine), "Juanbo", "secret-key")
        assertFailsWith<ConnectorError.Network> { c.fetchProfile() }
    }

    @Test
    fun networkErrorCauseChainContainsNoSecrets() = runTest {
        val engine = MockEngine {
            throw java.io.IOException("Request timeout has expired [url=https://retroachievements.org/API/x.php?u=Juanbo&y=secret-key]")
        }
        val c = RetroAchievementsConnector(HttpClient(engine), "Juanbo", "secret-key")
        val e = assertFailsWith<ConnectorError.Network> { c.fetchProfile() }
        var t: Throwable? = e
        var depth = 0
        while (t != null && depth++ < 10) {
            assertFalse("secret-key" in t.message.orEmpty() || "secret-key" in t.toString(), t.toString())
            assertFalse("Juanbo" in t.message.orEmpty() || "Juanbo" in t.toString(), t.toString())
            t = t.cause
        }
    }

    @Test
    fun gameWithEmptyAchievementsArrayReturnsEmptyDetail() = runTest {
        val c = connector { _, _ -> resource("game_progress_no_achievements.json") }
        val d = c.fetchGameDetail(GameKey(Platform.RETROACHIEVEMENTS, "7"))
        assertEquals(0, d.achievements.size)
        assertEquals(0, d.unlocks.size)
        assertEquals(listOf(BASE_GROUP_ID), d.groups.map { it.groupId })
    }
}
