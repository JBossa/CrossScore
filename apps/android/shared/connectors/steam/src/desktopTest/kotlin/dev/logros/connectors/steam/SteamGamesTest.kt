package dev.logros.connectors.steam

import dev.logros.core.connector.ConnectorError
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.UNKNOWN_UNLOCK_TIME
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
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

class SteamGamesTest {
    private val key = "SECRETKEY123"
    private val id64 = "76561197960287930"
    private val portal = GameKey(Platform.STEAM, "620")
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    private fun resource(name: String): String =
        checkNotNull(this::class.java.getResource("/steam/$name")) { "falta fixture $name" }.readText()

    private fun client(
        seen: MutableList<String> = mutableListOf(),
        override: (path: String) -> Pair<HttpStatusCode, String>? = { null },
    ): HttpClient = HttpClient(
        MockEngine { request ->
            seen.add(request.url.toString())
            val path = request.url.encodedPath
            val (status, body) = override(path) ?: (HttpStatusCode.OK to when {
                path.contains("GetOwnedGames") -> resource("owned_games.json")
                path.contains("GetSchemaForGame") -> resource("schema.json")
                path.contains("GetPlayerAchievements") -> resource("player_achievements.json")
                path.contains("GetGlobalAchievementPercentagesForApp") -> resource("global_percentages.json")
                else -> error("ruta inesperada $path")
            })
            respond(body, status, jsonHeaders)
        },
    )

    private fun connector(http: HttpClient) = SteamConnector(http, id64, key)

    @Test
    fun ownedGamesSkipsNeverPlayed() = runTest {
        val seen = mutableListOf<String>()
        val games = connector(client(seen)).fetchGames()
        assertEquals(2, games.size)
        val portal2 = games.first { it.game.key.externalId == "620" }
        assertEquals(Platform.STEAM, portal2.game.key.platform)
        assertEquals("Portal 2", portal2.game.title)
        assertEquals("https://cdn.cloudflare.steamstatic.com/steam/apps/620/library_600x900.jpg", portal2.game.coverUrl)
        assertEquals(
            "https://media.steampowered.com/steamcommunity/public/images/apps/620/2e478fc6874d06ae5baf0d147f6f21203291aa02.jpg",
            portal2.game.iconUrl,
        )
        assertEquals(1234, portal2.game.playtimeMinutes)
        assertNull(portal2.game.subPlatform)
        assertEquals(Instant.fromEpochSeconds(1700000000), portal2.lastActivityAt)
        assertEquals(portal2.lastActivityAt, portal2.game.lastPlayedAt)
        assertNull(portal2.earned)
        assertNull(portal2.total)
        assertNull(portal2.raAward)
        val tf2 = games.first { it.game.key.externalId == "440" }
        assertNull(tf2.game.iconUrl)
        assertTrue(seen.single().contains("include_appinfo=1"))
        assertTrue(seen.none { it.contains(key) })
    }

    @Test
    fun privateGameDetailsIsUnauthorized() = runTest {
        val http = client { if (it.contains("GetOwnedGames")) HttpStatusCode.OK to resource("owned_games_private.json") else null }
        val e = assertFailsWith<ConnectorError.Unauthorized> { connector(http).fetchGames() }
        assertEquals(STEAM_PRIVATE_MESSAGE, e.message)
    }

    @Test
    fun emptyLibraryIsEmptyList() = runTest {
        val http = client { if (it.contains("GetOwnedGames")) HttpStatusCode.OK to """{"response":{"game_count":0}}""" else null }
        assertTrue(connector(http).fetchGames().isEmpty())
    }

    @Test
    fun mapsDetailWithRarityAndUnlocks() = runTest {
        val seen = mutableListOf<String>()
        val detail = connector(client(seen)).fetchGameDetail(portal)
        assertEquals(1, detail.groups.size)
        assertTrue(detail.groups.single().isBase)
        assertEquals("Logros", detail.groups.single().name)
        assertEquals(3, detail.achievements.size)
        val first = detail.achievements[0]
        assertEquals("ACH.SURVIVE_CONTAINER_RIDE", first.key.externalId)
        assertEquals("Sobreviviente", first.name)
        assertEquals("Sobrevive al viaje en contenedor", first.description)
        assertEquals("https://cdn.akamai.steamstatic.com/steamcommunity/public/images/apps/620/abc.jpg", first.iconUrl)
        assertEquals(12.5, first.globalRarityPercent)
        assertEquals(3.25, detail.achievements[1].globalRarityPercent)
        assertNull(detail.achievements[2].globalRarityPercent)
        assertEquals(listOf(0, 1, 2), detail.achievements.map { it.displayOrder })
        assertNull(first.tier)
        assertNull(first.points)
        assertFalse(first.hidden)
        val unlock = detail.unlocks.first { it.achievement.externalId == "ACH.SURVIVE_CONTAINER_RIDE" }
        assertEquals(Instant.fromEpochSeconds(1300000000), unlock.unlockedAt)
        assertNull(unlock.hardcoreAt)
        assertEquals(2, detail.unlocks.size)
        assertTrue(seen.none { it.contains(key) })
    }

    @Test
    fun achievedWithoutTimeUsesUnknownUnlockTime() = runTest {
        val detail = connector(client()).fetchGameDetail(portal)
        val u = detail.unlocks.first { it.achievement.externalId == "ACH.HIDDEN" }
        assertEquals(UNKNOWN_UNLOCK_TIME, u.unlockedAt)
    }

    @Test
    fun hiddenAchievementWithoutDescription() = runTest {
        val detail = connector(client()).fetchGameDetail(portal)
        val hidden = detail.achievements.first { it.key.externalId == "ACH.HIDDEN" }
        assertTrue(hidden.hidden)
        assertEquals("", hidden.description)
    }

    @Test
    fun noStatsGameGivesEmptyDetail() = runTest {
        val http = client {
            when {
                it.contains("GetPlayerAchievements") -> HttpStatusCode.BadRequest to resource("player_achievements_no_stats.json")
                it.contains("GetSchemaForGame") -> HttpStatusCode.OK to resource("schema_no_achievements.json")
                else -> null
            }
        }
        val detail = connector(http).fetchGameDetail(portal)
        assertEquals(1, detail.groups.size)
        assertEquals(0, detail.achievements.size)
        assertEquals(0, detail.unlocks.size)
    }

    @Test
    fun privatePlayerAchievementsIsUnauthorized() = runTest {
        val http = client {
            if (it.contains("GetPlayerAchievements")) HttpStatusCode.Forbidden to resource("player_achievements_private.json") else null
        }
        val e = assertFailsWith<ConnectorError.Unauthorized> { connector(http).fetchGameDetail(portal) }
        assertEquals(STEAM_PRIVATE_MESSAGE, e.message)
    }

    @Test
    fun detailTitleComesFromOwnedGames() = runTest {
        val c = connector(client())
        c.fetchGames()
        assertEquals("Portal 2", c.fetchGameDetail(portal).game.title)
        // Sin fetchGames previo, sale de playerstats.gameName.
        assertEquals("Portal 2", connector(client()).fetchGameDetail(portal).game.title)
        // Con el nombre recordado distinto, gana el recordado.
        val http = client {
            if (it.contains("GetOwnedGames")) {
                HttpStatusCode.OK to """{"response":{"game_count":1,"games":[{"appid":620,"name":"Recordado","playtime_forever":5,"rtime_last_played":1}]}}"""
            } else {
                null
            }
        }
        val c2 = connector(http)
        c2.fetchGames()
        assertEquals("Recordado", c2.fetchGameDetail(portal).game.title)
    }

    @Test
    fun globalPercentages429IsRateLimited() = runTest {
        val http = client {
            if (it.contains("GetGlobalAchievementPercentagesForApp")) HttpStatusCode.TooManyRequests to "slow" else null
        }
        assertFailsWith<ConnectorError.RateLimited> { connector(http).fetchGameDetail(portal) }
    }

    @Test
    fun otherBadRequestIsUnexpected() = runTest {
        val http = client {
            if (it.contains("GetPlayerAchievements")) {
                HttpStatusCode.BadRequest to """{"playerstats":{"error":"Invalid appid","success":false}}"""
            } else {
                null
            }
        }
        val e = assertFailsWith<ConnectorError.Unexpected> { connector(http).fetchGameDetail(portal) }
        assertEquals("Steam respondió HTTP 400", e.message)
    }

    @Test
    fun unparseableNoStatsBodyStillCountsAsNoStats() = runTest {
        val http = client {
            if (it.contains("GetPlayerAchievements")) HttpStatusCode.BadRequest to "<html>Requested app has no stats</html>" else null
        }
        assertEquals(0, connector(http).fetchGameDetail(portal).unlocks.size)
    }

    @Test
    fun serverErrorsOnSchemaOrPlayerAchievementsAreNotEmptyDetail() = runTest {
        for (endpoint in listOf("GetSchemaForGame", "GetPlayerAchievements")) {
            val http = client { if (it.contains(endpoint)) HttpStatusCode.InternalServerError to "boom" else null }
            assertFailsWith<ConnectorError.Unexpected>(endpoint) { connector(http).fetchGameDetail(portal) }
        }
    }

    @Test
    fun globalPercentagesFailureLeavesNullRarity() = runTest {
        val http = client {
            if (it.contains("GetGlobalAchievementPercentagesForApp")) HttpStatusCode.InternalServerError to "boom" else null
        }
        val detail = connector(http).fetchGameDetail(portal)
        assertEquals(3, detail.achievements.size)
        assertTrue(detail.achievements.all { it.globalRarityPercent == null })
    }

    @Test
    fun notPublicTextInSuccessfulBodyIsNormalDetail() = runTest {
        val seen = mutableListOf<String>()
        val http = client(seen) {
            if (it.contains("GetPlayerAchievements")) HttpStatusCode.OK to resource("player_achievements_text_not_public.json") else null
        }
        val detail = connector(http).fetchGameDetail(portal)
        assertEquals(3, detail.achievements.size)
        assertEquals(2, detail.unlocks.size)
        // Solo se usan apiname/achieved/unlocktime: no se piden textos traducidos.
        assertFalse(seen.single { it.contains("GetPlayerAchievements") }.contains("l="))
    }

    @Test
    fun schemaWithoutAchievementsMakesOnlyOneRequest() = runTest {
        val seen = mutableListOf<String>()
        val http = client(seen) {
            if (it.contains("GetSchemaForGame")) HttpStatusCode.OK to resource("schema_no_achievements.json") else null
        }
        val c = connector(http)
        c.fetchGames()
        seen.clear()
        val detail = c.fetchGameDetail(portal)
        assertEquals(1, seen.size)
        assertTrue(seen.single().contains("GetSchemaForGame"))
        assertEquals("Portal 2", detail.game.title)
        assertEquals(1, detail.groups.size)
        assertEquals(0, detail.achievements.size)
        assertEquals(0, detail.unlocks.size)
    }

    @Test
    fun noStatsJsonWithAchievementSchemaGivesNoUnlocks() = runTest {
        // El esquema sin logros ya no llega a GetPlayerAchievements; se sigue cubriendo el 400 "no stats" en JSON.
        val http = client {
            if (it.contains("GetPlayerAchievements")) HttpStatusCode.BadRequest to resource("player_achievements_no_stats.json") else null
        }
        val detail = connector(http).fetchGameDetail(portal)
        assertEquals(3, detail.achievements.size)
        assertEquals(0, detail.unlocks.size)
    }
}
