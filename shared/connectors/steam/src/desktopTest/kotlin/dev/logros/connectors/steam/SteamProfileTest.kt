package dev.logros.connectors.steam

import dev.logros.core.connector.ConnectorError
import dev.logros.core.model.Platform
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

class SteamProfileTest {
    private val key = "SECRETKEY123"
    private val id64 = "76561197960287930"
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    private fun resource(name: String): String =
        checkNotNull(this::class.java.getResource("/steam/$name")) { "falta fixture $name" }.readText()

    private class Seen(val url: String, val keyHeader: String?)

    private fun client(
        seen: MutableList<Seen> = mutableListOf(),
        override: (path: String) -> Pair<HttpStatusCode, String>? = { null },
    ): HttpClient = HttpClient(
        MockEngine { request ->
            seen.add(Seen(request.url.toString(), request.headers["x-webapi-key"]))
            val path = request.url.encodedPath
            val (status, body) = override(path) ?: (HttpStatusCode.OK to when {
                path.contains("ResolveVanityURL") -> resource("resolve_vanity_ok.json")
                path.contains("GetPlayerSummaries") -> resource("player_summaries.json")
                path.contains("GetBadges") -> resource("badges.json")
                path.contains("GetProfileItemsEquipped") -> resource("profile_items.json")
                path.contains("GetRecentlyPlayedGames") -> resource("recently_played.json")
                else -> error("ruta inesperada $path")
            })
            respond(body, status, jsonHeaders)
        },
    )

    @Test
    fun resolvesAllInputForms() = runTest {
        val seen = mutableListOf<Seen>()
        val http = client(seen)
        val vanityForms = listOf(
            "https://steamcommunity.com/id/gabelogannewell/",
            "steamcommunity.com/id/gabelogannewell?x=1",
            "gabelogannewell",
        )
        for (input in vanityForms) assertEquals(id64, resolveSteamId(http, key, input))
        assertEquals(vanityForms.size, seen.count { it.url.contains("ResolveVanityURL") })
        assertTrue(seen.all { it.url.contains("vanityurl=gabelogannewell") })
        seen.clear()
        val idForms = listOf(
            "https://www.steamcommunity.com/profiles/$id64/",
            "http://steamcommunity.com/profiles/$id64?a=b",
            id64,
        )
        for (input in idForms) assertEquals(id64, resolveSteamId(http, key, input))
        assertTrue(seen.isEmpty())
    }

    @Test
    fun unknownVanityIsNotFound() = runTest {
        val http = client {
            if (it.contains("ResolveVanityURL")) HttpStatusCode.OK to resource("resolve_vanity_nomatch.json") else null
        }
        val e = assertFailsWith<ConnectorError.Unauthorized> { resolveSteamId(http, key, "nadie") }
        assertEquals(STEAM_NOT_FOUND_MESSAGE, e.message)
    }

    @Test
    fun apiKeyTravelsInHeaderNotUrl() = runTest {
        val seen = mutableListOf<Seen>()
        val http = client(seen)
        resolveSteamId(http, key, "gabelogannewell")
        SteamConnector(http, id64, key).fetchProfile()
        assertTrue(seen.size >= 4)
        assertTrue(seen.none { it.url.contains(key) })
        assertTrue(seen.all { it.keyHeader == key })
    }

    @Test
    fun mapsProfileWithLevelAndBackground() = runTest {
        val a = SteamConnector(client(), id64, key).fetchProfile()
        assertEquals(Platform.STEAM, a.platform)
        assertEquals(id64, a.externalId)
        assertEquals("Rabscuttle", a.username)
        assertEquals("https://avatars.steamstatic.com/c5d56249ee5d28a07db4ac9f7f60af961fab5426_full.jpg", a.avatarUrl)
        assertEquals("42", a.nativeStats["level"])
        assertEquals("12345", a.nativeStats["xp"])
        assertEquals("155", a.nativeStats["xpNeeded"])
        assertEquals("3", a.nativeStats["badgeCount"])
        val base = "https://shared.cloudflare.steamstatic.com/community_assets/images/"
        assertEquals(base + "items/1263950/abc.jpg", a.nativeStats["backgroundImage"])
        assertEquals(base + "items/1263950/abc.webm", a.nativeStats["backgroundWebm"])
        assertEquals(base + "items/1263950/abc.mp4", a.nativeStats["backgroundMp4"])
    }

    @Test
    fun privateProfileIsUnauthorizedWithGuide() = runTest {
        val http = client {
            if (it.contains("GetPlayerSummaries")) HttpStatusCode.OK to resource("player_summaries_private.json") else null
        }
        val e = assertFailsWith<ConnectorError.Unauthorized> { SteamConnector(http, id64, key).fetchProfile() }
        assertEquals(STEAM_PRIVATE_MESSAGE, e.message)
    }

    @Test
    fun invalidKeyIs403() = runTest {
        val http = client { HttpStatusCode.Forbidden to "<html>Forbidden</html>" }
        val e = assertFailsWith<ConnectorError.Unauthorized> { SteamConnector(http, id64, key).fetchProfile() }
        assertEquals(STEAM_INVALID_KEY_MESSAGE, e.message)
        assertFalse(e.message!!.contains(key))
        val e2 = assertFailsWith<ConnectorError.Unauthorized> { resolveSteamId(http, key, "vanity") }
        assertEquals(STEAM_INVALID_KEY_MESSAGE, e2.message)
    }

    @Test
    fun badgesFailureDoesNotFailProfile() = runTest {
        val http = client {
            if (it.contains("GetBadges")) HttpStatusCode.InternalServerError to "boom" else null
        }
        val a = SteamConnector(http, id64, key).fetchProfile()
        assertNull(a.nativeStats["level"])
        assertEquals("Rabscuttle", a.username)
        assertTrue(a.nativeStats.containsKey("backgroundImage"))
    }

    @Test
    fun profileSumsRecentPlaytime() = runTest {
        val a = SteamConnector(client(), id64, key).fetchProfile()
        assertEquals("150", a.nativeStats["playtime2WeeksMinutes"])
    }

    @Test
    fun profileWithoutRecentGamesHasNoKey() = runTest {
        val http = client {
            if (it.contains("GetRecentlyPlayedGames")) HttpStatusCode.OK to """{"response":{"total_count":0}}""" else null
        }
        val a = SteamConnector(http, id64, key).fetchProfile()
        assertFalse(a.nativeStats.containsKey("playtime2WeeksMinutes"))
    }

    @Test
    fun recentPlaytimeFailureStillReturnsProfile() = runTest {
        val http = client {
            if (it.contains("GetRecentlyPlayedGames")) HttpStatusCode.InternalServerError to "boom" else null
        }
        val a = SteamConnector(http, id64, key).fetchProfile()
        assertFalse(a.nativeStats.containsKey("playtime2WeeksMinutes"))
        assertEquals("Rabscuttle", a.username)
    }
}
