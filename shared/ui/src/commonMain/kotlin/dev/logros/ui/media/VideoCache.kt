package dev.logros.ui.media

import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import okio.buffer
import okio.use
import okio.ByteString.Companion.encodeUtf8

/** Tiempo máximo de la descarga del video (el cliente compartido corta a los 30 s). */
private const val TIEMPO_DESCARGA_MS = 5 * 60_000L

/**
 * Guarda el video en `<dir>/backgrounds/<sha256(url)>.mp4` una sola vez; al guardar uno nuevo borra
 * los demás. Una descarga fallida no se reintenta durante la sesión (esta instancia).
 */
class VideoCache(private val http: HttpClient, dir: String) {
    private val fs = FileSystem.SYSTEM
    private val carpeta: Path = dir.toPath() / "backgrounds"
    private val candado = Mutex()
    private val fallidas = mutableSetOf<String>()

    /** Ruta local del video, o `null` si la descarga falla. */
    suspend fun localPath(url: String): String? = candado.withLock {
        if (url in fallidas) return@withLock null
        val destino = carpeta / (url.encodeUtf8().sha256().hex() + ".mp4")
        try {
            withContext(Dispatchers.IO) {
                val tamano = fs.metadataOrNull(destino)?.size ?: 0L
                if (tamano <= 0L) descargar(url, destino)
                destino.toString()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            fallidas += url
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
                val canal = respuesta.bodyAsChannel()
                val buffer = ByteArray(64 * 1024)
                fs.sink(temporal).buffer().use { salida ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = canal.readAvailable(buffer, 0, buffer.size)
                        if (n < 0) break
                        salida.write(buffer, 0, n)
                    }
                }
            }
            fs.atomicMove(temporal, destino)
        } finally {
            fs.delete(temporal)
        }
        // Un solo video guardado: se borran los demás (y restos de descargas viejas).
        fs.list(carpeta).forEach { if (it.name != destino.name) fs.delete(it) }
    }
}
