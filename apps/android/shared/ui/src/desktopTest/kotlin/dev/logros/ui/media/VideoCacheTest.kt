package dev.logros.ui.media

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.http.HttpStatusCode
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.writeFully
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.withTimeout
import okio.FileSystem
import okio.ForwardingFileSystem
import okio.IOException
import okio.Path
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
    /** Ámbito de vida de la app (AppScope en producción): las descargas corren aquí, no en el del que llama. */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @AfterTest fun limpiar() {
        appScope.cancel()
        dir.deleteRecursively()
    }

    private fun cache(http: HttpClient, fs: FileSystem = FileSystem.SYSTEM) = VideoCache(http, dir.absolutePath, appScope, fs)

    private fun cliente(status: HttpStatusCode, contador: IntArray) = HttpClient(MockEngine {
        contador[0]++
        respond(content = "VIDEO-${it.url}", status = status)
    })

    @Test fun primeraLlamadaDescargaYSegundaUsaElArchivo() = runTest {
        val n = intArrayOf(0)
        val vc = cache(cliente(HttpStatusCode.OK, n))
        val ruta = assertNotNull(vc.localPath("https://cdn.test/a.mp4"))
        assertTrue(File(ruta).exists())
        assertEquals("VIDEO-https://cdn.test/a.mp4", File(ruta).readText())
        assertTrue(ruta.contains("backgrounds"))
        assertTrue(ruta.endsWith(".mp4"))
        assertEquals(ruta, vc.localPath("https://cdn.test/a.mp4"))
        assertEquals(1, n[0])
        // una instancia nueva también reutiliza el archivo ya guardado
        assertEquals(ruta, cache(cliente(HttpStatusCode.OK, n)).localPath("https://cdn.test/a.mp4"))
        assertEquals(1, n[0])
    }

    @Test fun unaUrlNuevaBorraLaAnterior() = runTest {
        val n = intArrayOf(0)
        val vc = cache(cliente(HttpStatusCode.OK, n))
        val a = assertNotNull(vc.localPath("https://cdn.test/a.mp4"))
        val b = assertNotNull(vc.localPath("https://cdn.test/b.mp4"))
        assertFalse(File(a).exists())
        assertTrue(File(b).exists())
        assertEquals(1, File(dir, "backgrounds").listFiles()!!.size)
    }

    @Test fun errorDevuelveNullYNoReintentaEnLaSesion() = runTest {
        val n = intArrayOf(0)
        val vc = cache(cliente(HttpStatusCode.NotFound, n))
        assertNull(vc.localPath("https://cdn.test/x.mp4"))
        assertNull(vc.localPath("https://cdn.test/x.mp4"))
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
        val ruta = runBlocking { cache(http).localPath("https://cdn.test/lento.mp4") }
        assertEquals(4L * trozo.size, File(assertNotNull(ruta)).length())
        assertFalse(File(dir, "backgrounds").listFiles()!!.any { it.name.endsWith(".part") })
    }

    /** Respuesta lenta en [trozos] trozos de 100 KiB, uno cada [pausaMs]. */
    private fun clienteLento(contador: IntArray, trozos: Int = 6, pausaMs: Long = 100): HttpClient {
        val trozo = ByteArray(100 * 1024) { 3 }
        return HttpClient(MockEngine {
            contador[0]++
            respond(
                content = ByteChannel(autoFlush = true).also { canal ->
                    GlobalScope.launch {
                        repeat(trozos) { canal.writeFully(trozo); delay(pausaMs) }
                        canal.close()
                    }
                },
                status = HttpStatusCode.OK,
            )
        })
    }

    @Test fun laDescargaSigueAunqueSeCanceleQuienLlama() = runBlocking {
        val n = intArrayOf(0)
        val vc = cache(clienteLento(n))
        // Pantalla que pide el video y se va (navegación) a mitad de la descarga.
        val pantalla = launch(Dispatchers.Default) { vc.localPath("https://cdn.test/v.mp4") }
        delay(150)
        pantalla.cancelAndJoin()
        // Otra pantalla lo pide: se espera la misma descarga, que no se reinició.
        val ruta = assertNotNull(withTimeout(10_000) { vc.localPath("https://cdn.test/v.mp4") })
        assertEquals(6L * 100 * 1024, File(ruta).length())
        assertEquals(1, n[0])
    }

    @Test fun cuerpoTruncadoSeRechazaYNoSeGuarda() = runTest {
        val n = intArrayOf(0)
        val http = HttpClient(MockEngine {
            n[0]++
            respond(
                content = ByteReadChannel("solo-esto"),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentLength, "1000"),
            )
        })
        val vc = cache(http)
        assertNull(vc.localPath("https://cdn.test/t.mp4"))
        assertEquals(0, File(dir, "backgrounds").listFiles()?.size ?: 0)
        // Ni se reintenta en la sesión ni lo da por bueno otra instancia.
        assertNull(vc.localPath("https://cdn.test/t.mp4"))
        assertEquals(1, n[0])
    }

    @Test fun cuerpoCompletoConContentLengthSeAcepta() = runTest {
        val cuerpo = "0123456789"
        val http = HttpClient(MockEngine {
            respond(
                content = ByteReadChannel(cuerpo),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentLength, cuerpo.length.toString()),
            )
        })
        val ruta = assertNotNull(cache(http).localPath("https://cdn.test/c.mp4"))
        assertEquals(cuerpo, File(ruta).readText())
    }

    @Test fun borrarUnArchivoBloqueadoNoFallaLaDescarga() = runTest {
        // Como Windows con el video viejo abierto por Media Foundation: borrar lanza.
        val bloqueado = object : ForwardingFileSystem(FileSystem.SYSTEM) {
            override fun delete(path: Path, mustExist: Boolean) {
                throw IOException("archivo en uso: $path")
            }
        }
        val viejo = File(File(dir, "backgrounds").apply { mkdirs() }, "viejo.mp4").apply { writeText("viejo") }
        val n = intArrayOf(0)
        val ruta = assertNotNull(cache(cliente(HttpStatusCode.OK, n), bloqueado).localPath("https://cdn.test/n.mp4"))
        assertEquals("VIDEO-https://cdn.test/n.mp4", File(ruta).readText())
        assertTrue(viejo.exists())
    }

    @Test fun unVideoQueElReproductorNoAbreNoSeVuelveADar() = runTest {
        val n = intArrayOf(0)
        val vc = cache(cliente(HttpStatusCode.OK, n))
        assertNotNull(vc.localPath("https://cdn.test/r.mp4"))
        vc.reportPlaybackFailure("https://cdn.test/r.mp4")
        assertNull(vc.localPath("https://cdn.test/r.mp4"))
        assertEquals(1, n[0])
    }

    @Test fun pedirDeNuevoTrasBorrarseElArchivoLoVuelveADescargar() = runTest {
        val n = intArrayOf(0)
        val vc = cache(cliente(HttpStatusCode.OK, n))
        val a = assertNotNull(vc.localPath("https://cdn.test/a.mp4"))
        assertNotNull(vc.localPath("https://cdn.test/b.mp4"))
        assertFalse(File(a).exists())
        assertEquals(a, vc.localPath("https://cdn.test/a.mp4"))
        assertTrue(File(a).exists())
        assertEquals(3, n[0])
    }
}
