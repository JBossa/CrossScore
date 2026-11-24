package dev.logros.ui.media

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.http.HttpStatusCode
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

@OptIn(DelicateCoroutinesApi::class)
class VideoCacheTest {
    private val dir: File = Files.createTempDirectory("logros-video").toFile()

    @AfterTest fun limpiar() { dir.deleteRecursively() }

    private fun cliente(status: HttpStatusCode, contador: IntArray) = HttpClient(MockEngine {
        contador[0]++
        respond(content = "VIDEO-${it.url}", status = status)
    })

    @Test fun primeraLlamadaDescargaYSegundaUsaElArchivo() = runTest {
        val n = intArrayOf(0)
        val cache = VideoCache(cliente(HttpStatusCode.OK, n), dir.absolutePath)
        val ruta = assertNotNull(cache.localPath("https://cdn.test/a.mp4"))
        assertTrue(File(ruta).exists())
        assertEquals("VIDEO-https://cdn.test/a.mp4", File(ruta).readText())
        assertTrue(ruta.contains("backgrounds"))
        assertTrue(ruta.endsWith(".mp4"))
        assertEquals(ruta, cache.localPath("https://cdn.test/a.mp4"))
        assertEquals(1, n[0])
        // una instancia nueva también reutiliza el archivo ya guardado
        assertEquals(ruta, VideoCache(cliente(HttpStatusCode.OK, n), dir.absolutePath).localPath("https://cdn.test/a.mp4"))
        assertEquals(1, n[0])
    }

    @Test fun unaUrlNuevaBorraLaAnterior() = runTest {
        val n = intArrayOf(0)
        val cache = VideoCache(cliente(HttpStatusCode.OK, n), dir.absolutePath)
        val a = assertNotNull(cache.localPath("https://cdn.test/a.mp4"))
        val b = assertNotNull(cache.localPath("https://cdn.test/b.mp4"))
        assertFalse(File(a).exists())
        assertTrue(File(b).exists())
        assertEquals(1, File(dir, "backgrounds").listFiles()!!.size)
    }

    @Test fun errorDevuelveNullYNoReintentaEnLaSesion() = runTest {
        val n = intArrayOf(0)
        val cache = VideoCache(cliente(HttpStatusCode.NotFound, n), dir.absolutePath)
        assertNull(cache.localPath("https://cdn.test/x.mp4"))
        assertNull(cache.localPath("https://cdn.test/x.mp4"))
        assertEquals(1, n[0])
        assertEquals(0, File(dir, "backgrounds").listFiles()?.size ?: 0)
    }

    @Test fun descargaLentaPeroConProgresoNoLaCortaElLimiteDelCliente() {
        // Cliente con límite de 150 ms; la respuesta llega en trozos durante ~400 ms.
        val trozo = ByteArray(100 * 1024) { 7 }
        val http = HttpClient(MockEngine {
            respond(
                content = ByteChannel(autoFlush = true).also { canal ->
                    GlobalScope.launch {
                        repeat(4) { canal.writeFully(trozo); delay(100) }
                        canal.close()
                    }
                },
                status = HttpStatusCode.OK,
            )
        }) { install(HttpTimeout) { requestTimeoutMillis = 150 } }
        val ruta = runBlocking { VideoCache(http, dir.absolutePath).localPath("https://cdn.test/lento.mp4") }
        assertEquals(4L * trozo.size, File(assertNotNull(ruta)).length())
        assertFalse(File(dir, "backgrounds").listFiles()!!.any { it.name.endsWith(".part") })
    }
}
