package dev.logros.ui.games.catalog

import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.data.secrets.InMemorySecretStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.encodedPath
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class IgdbBacklogCatalogTest {
    @Test
    fun encuentraElInicioDeUnaPalabra() = compruebaFragmentos("ratche", """where name ~ *"ratche"*;""")

    @Test
    fun encuentraElMedioDeUnaPalabra() = compruebaFragmentos("atchet", """where name ~ *"atchet"*;""")

    @Test
    fun encuentraTodosLosFragmentosEnCualquierOrden() =
        compruebaFragmentos("RaTcHeT  cla", """where name ~ *"RaTcHeT"* & name ~ *"cla"*;""")

    @Test
    fun combinaResultadosYOrdenaPorPrefijoYVotos() = runBlocking {
        conCatalogo({ cuerpo ->
            assertTrue("total_rating_count" in cuerpo)
            if (cuerpo.startsWith("search ")) {
                respond("""[{"id":6,"name":"Nombre localizado"},{"id":4,"name":"Super Ratchet","total_rating_count":90}]""")
            } else {
                assertTrue("""where name ~ *"ratche"*;""" in cuerpo)
                respond(
                    """[{"id":5,"name":"Xratchet","total_rating_count":200},
                       {"id":4,"name":"Super Ratchet","total_rating_count":90},
                       {"id":3,"name":"Bonus: Ratchet","total_rating_count":100},
                       {"id":2,"name":"Ratchet sin votos"},
                       {"id":1,"name":"Ratchet & Clank","total_rating_count":10}]""",
                )
            }
        }) { catalogo ->
            val juegos = IgdbBacklogCatalog(catalogo).search("ratche")

            assertEquals(listOf(1L, 2L, 3L, 4L, 5L, 6L), juegos.map { it.id })
        }
    }

    @Test
    fun escapaTextoYConservaLaBusquedaDeSimbolos() = runBlocking {
        val consultas = mutableListOf<String>()
        conCatalogo({ cuerpo ->
            consultas += cuerpo
            respond("[]")
        }) { catalogo ->
            val backlog = IgdbBacklogCatalog(catalogo)
            assertTrue(backlog.search(" \t ").isEmpty())
            assertTrue(consultas.isEmpty())
            assertTrue(backlog.search("*%_!").isEmpty())
            assertTrue("""search "*%_!";""" in consultas.single())
            consultas.clear()

            assertTrue(backlog.search("""A\"*%_;""").isEmpty())

            assertEquals(2, consultas.size)
            assertTrue(consultas.any { """search "A\\\"*%_;";""" in it })
            assertTrue(consultas.any { """where name ~ *"A\\\\\"\\*\\%\\_;"*;""" in it })
        }
    }

    @Test
    fun propagaElErrorDeLaConsultaParcial() = runBlocking {
        conCatalogo({ cuerpo ->
            if ("where name ~" in cuerpo) respond("", HttpStatusCode.ServiceUnavailable) else respond("[]")
        }) { catalogo ->
            val error = assertFailsWith<IllegalStateException> { IgdbBacklogCatalog(catalogo).search("ratche") }
            assertEquals("IGDB respondió con el código 503.", error.message)
        }
    }

    @Test
    fun laIdentificacionAutomaticaSigueUsandoSoloSearch() = runBlocking {
        val consultas = mutableListOf<String>()
        conCatalogo({ cuerpo ->
            consultas += cuerpo
            respond("""[{"id":1,"name":"Ratchet & Clank"}]""")
        }) { catalogo ->
            val juego = catalogo.findBestMatch(GameKey(Platform.PSN, "NPWR123"), "Ratchet & Clank™", null)

            assertEquals(1L, juego?.id)
            assertTrue(consultas.single().startsWith("""search "Ratchet & Clank"; fields"""))
        }
    }

    private fun compruebaFragmentos(consulta: String, filtro: String) = runBlocking {
        conCatalogo({ cuerpo ->
            if (cuerpo.startsWith("search ")) {
                assertTrue("sort " !in cuerpo)
                respond("[]")
            } else {
                assertTrue(filtro in cuerpo)
                respond("""[{"id":1,"name":"Ratchet & Clank"},{"id":2,"name":"Clank & Ratchet"}]""")
            }
        }) { catalogo ->
            val juegos = IgdbBacklogCatalog(catalogo).search(consulta)

            assertEquals(listOf(1L, 2L), juegos.map { it.id }.sorted())
        }
    }

    private suspend fun conCatalogo(
        responder: MockRequestHandleScope.(String) -> HttpResponseData,
        prueba: suspend (IgdbCatalog) -> Unit,
    ) {
        HttpClient(MockEngine { solicitud ->
            if (solicitud.url.host == "id.twitch.tv") {
                respond("""{"access_token":"test-access","expires_in":3600}""")
            } else {
                assertEquals("/v4/games", solicitud.url.encodedPath)
                responder((solicitud.body as TextContent).text)
            }
        }).use { http ->
            val catalogo = IgdbCatalog(http, InMemorySecretStore())
            catalogo.connect("test-client", "test-secret")
            prueba(catalogo)
        }
    }
}
