package dev.logros.connectors.steamgriddb

import dev.logros.core.art.GameArt
import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SteamGridDbArtSourceTest {
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")
    private val paths = mutableListOf<String>()

    /** API falsa: cada ruta (sin el prefijo /api/v2) responde con su cuerpo, o 404 si no está. */
    private fun source(routes: Map<String, String>) = SteamGridDbArtSource(
        SteamGridDbApi(
            HttpClient(MockEngine { request ->
                val path = request.url.encodedPath.removePrefix("/api/v2")
                paths.add(path)
                val body = routes[path]
                if (body == null) respond("", HttpStatusCode.NotFound, jsonHeaders)
                else respond(body, HttpStatusCode.OK, jsonHeaders)
            }),
            "k",
        ),
    )

    private fun list(url: String) = """{"success":true,"data":[{"id":1,"url":"$url"}]}"""

    private fun game(platform: Platform, id: String, title: String) =
        Game(GameKey(platform, id), title, null, null, null, null, null)

    private val artRoutes = mapOf(
        "/heroes/game/9" to list("https://cdn/h.png"),
        "/logos/game/9" to list("https://cdn/l.png"),
        "/grids/game/9" to list("https://cdn/p.png"),
    )

    @Test
    fun steamUsesAppIdThenTitle() = runTest {
        val art = source(
            artRoutes + ("/search/autocomplete/Portal%202" to """{"success":true,"data":[{"id":9}]}"""),
        ).find(game(Platform.STEAM, "620", "Portal 2™"))
        assertEquals(GameArt(9, "https://cdn/h.png", "https://cdn/l.png", "https://cdn/p.png"), art)
        assertEquals("/games/steam/620", paths.first())
        assertEquals("/search/autocomplete/Portal%202", paths[1])
    }

    @Test
    fun steamAppIdFoundSkipsSearch() = runTest {
        val art = source(artRoutes + ("/games/steam/620" to """{"success":true,"data":{"id":9}}"""))
            .find(game(Platform.STEAM, "620", "Portal 2"))
        assertEquals(9L, art?.sgdbId)
        assertTrue(paths.none { it.startsWith("/search") })
    }

    @Test
    fun psnSearchesByCleanTitle() = runTest {
        val art = source(
            artRoutes + ("/search/autocomplete/DEAD%20OR%20ALIVE%205%20PLUS" to """{"success":true,"data":[{"id":9}]}"""),
        ).find(game(Platform.PSN, "NPWR1", "DEAD OR ALIVE 5 PLUS (PS4)"))
        assertEquals(9L, art?.sgdbId)
        assertEquals("/search/autocomplete/DEAD%20OR%20ALIVE%205%20PLUS", paths.first())
    }

    @Test
    fun blankCleanTitleIsNotFound() = runTest {
        assertNull(source(emptyMap()).find(game(Platform.PSN, "NPWR1", "™")))
        assertTrue(paths.isEmpty())
    }

    /** En Steam el appId no depende del título: un título que queda vacío al limpiarlo no impide probarlo. */
    @Test
    fun steamWithBlankCleanTitleStillTriesAppId() = runTest {
        val art = source(artRoutes + ("/games/steam/620" to """{"success":true,"data":{"id":9}}"""))
            .find(game(Platform.STEAM, "620", "™"))
        assertEquals(9L, art?.sgdbId)
        paths.clear()
        assertNull(source(emptyMap()).find(game(Platform.STEAM, "620", "™")))
        assertEquals(listOf("/games/steam/620"), paths)
    }

    /** Un juego encontrado pero sin ninguna imagen cuenta como «no encontrado» (se reintenta pasado un tiempo). */
    @Test
    fun noImagesIsNotFound() = runTest {
        assertNull(
            source(mapOf("/search/autocomplete/X" to """{"success":true,"data":[{"id":9}]}"""))
                .find(game(Platform.XBOX, "1", "X")),
        )
    }

    @Test
    fun portraitThumbIsKept() = runTest {
        val routes = mapOf(
            "/search/autocomplete/X" to """{"success":true,"data":[{"id":9}]}""",
            "/grids/game/9" to """{"success":true,"data":[{"id":1,"url":"https://cdn/p.png","thumb":"https://cdn/p_t.png"}]}""",
        )
        val art = source(routes).find(game(Platform.XBOX, "1", "X"))
        assertEquals(GameArt(9, null, null, "https://cdn/p.png", "https://cdn/p_t.png"), art)
    }

    @Test
    fun partialArtIsKept() = runTest {
        val routes = artRoutes - "/logos/game/9" + ("/search/autocomplete/X" to """{"success":true,"data":[{"id":9}]}""")
        val art = source(routes).find(game(Platform.XBOX, "1", "X"))
        assertEquals(GameArt(9, "https://cdn/h.png", null, "https://cdn/p.png"), art)
    }

    @Test
    fun unknownGameIsNull() = runTest {
        assertNull(source(emptyMap()).find(game(Platform.PSN, "1", "Nada")))
    }
}
