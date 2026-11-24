package dev.logros.ui.media

import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.contentLength
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.IO
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okio.ByteString.Companion.encodeUtf8
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import okio.buffer
import okio.use

/** Tiempo máximo de la descarga del video (el cliente compartido corta a los 30 s). */
private const val TIEMPO_DESCARGA_MS = 5 * 60_000L

/**
 * Guarda el video en `<dir>/backgrounds/<sha256(url)>.mp4` una sola vez; al guardar uno nuevo borra
 * los demás. Una descarga fallida no se reintenta durante la sesión (esta instancia).
 *
 * Cada descarga corre en [scope] (el ámbito de la app), una por URL: si la pantalla que la pidió se va, la
 * descarga sigue y la próxima llamada espera esa misma. [fs] solo se cambia en pruebas.
 */
class VideoCache(
    private val http: HttpClient,
    dir: String,
    private val scope: CoroutineScope,
    private val fs: FileSystem = FileSystem.SYSTEM,
) {
    private val carpeta: Path = dir.toPath() / "backgrounds"
    /** Protege [trabajos]. */
    private val candado = Mutex()
    /** Una escritura en disco a la vez (descarga y limpieza de los videos viejos). */
    private val disco = Mutex()
    /** Una descarga por URL; su resultado (ruta o null si falló) queda para el resto de la sesión. */
    private val trabajos = mutableMapOf<String, Deferred<String?>>()
    /** URLs que el reproductor no pudo abrir: no se vuelven a dar en la sesión. */
    private val rotas = MutableStateFlow<Set<String>>(emptySet())

    /** Ruta local del video, o `null` si la descarga falla (o el reproductor ya no pudo abrirlo). */
    suspend fun localPath(url: String): String? {
        if (url in rotas.value) return null
        val trabajo = candado.withLock {
            val previo = trabajos[url]
            if (previo != null && !archivoPerdido(previo)) {
                previo
            } else {
                scope.async(Dispatchers.IO) { obtener(url) }.also { trabajos[url] = it }
            }
        }
        // Cancelar al que espera no cancela la descarga (corre en [scope]).
        return trabajo.await()
    }

    /** El reproductor no pudo abrir el video de [url]: en lo que queda de sesión solo se ve la imagen. */
    fun reportPlaybackFailure(url: String) {
        rotas.update { it + url }
    }

    /** Descarga ya terminada con éxito cuyo archivo se borró después (al guardar otro video): hay que bajarlo de nuevo. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun archivoPerdido(d: Deferred<String?>): Boolean {
        if (!d.isCompleted || d.isCancelled) return d.isCancelled
        val ruta = runCatching { d.getCompleted() }.getOrNull() ?: return false
        return !fs.exists(ruta.toPath())
    }

    private suspend fun obtener(url: String): String? = disco.withLock {
        val destino = carpeta / (url.encodeUtf8().sha256().hex() + ".mp4")
        try {
            val tamano = fs.metadataOrNull(destino)?.size ?: 0L
            if (tamano <= 0L) descargar(url, destino)
            destino.toString()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun descargar(url: String, destino: Path) {
        fs.createDirectories(carpeta)
        val temporal = carpeta / (destino.name + ".part")
        try {
            // Streaming a disco (sin cargar el cuerpo en memoria) y con un límite propio, mayor al del cliente.
            http.prepareGet(url) {
                timeout {
                    requestTimeoutMillis = TIEMPO_DESCARGA_MS
                    socketTimeoutMillis = TIEMPO_DESCARGA_MS
                }
            }.execute { respuesta ->
                if (!respuesta.status.isSuccess()) error("HTTP ${respuesta.status.value}")
                // Con Content-Encoding el largo es el del cuerpo comprimido: solo se compara sin codificar.
                val codificado = respuesta.headers[HttpHeaders.ContentEncoding]
                    ?.let { !it.equals("identity", ignoreCase = true) } ?: false
                val esperado = if (codificado) null else respuesta.contentLength()
                val canal = respuesta.bodyAsChannel()
                val buffer = ByteArray(64 * 1024)
                var escritos = 0L
                fs.sink(temporal).buffer().use { salida ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = canal.readAvailable(buffer, 0, buffer.size)
                        if (n < 0) break
                        salida.write(buffer, 0, n)
                        escritos += n
                    }
                }
                // Conexión cerrada antes de tiempo: un video truncado no se guarda.
                if (esperado != null && escritos != esperado) error("descarga incompleta: $escritos de $esperado bytes")
            }
            fs.atomicMove(temporal, destino)
        } finally {
            borrar(temporal)
        }
        // Un solo video guardado: se borran los demás (y restos de descargas viejas). En Windows el anterior puede
        // seguir abierto por el reproductor: si no se puede borrar, queda para la próxima vez.
        runCatching { fs.list(carpeta) }.getOrDefault(emptyList()).forEach { if (it.name != destino.name) borrar(it) }
    }

    private fun borrar(p: Path) {
        runCatching { fs.delete(p) }
    }
}
