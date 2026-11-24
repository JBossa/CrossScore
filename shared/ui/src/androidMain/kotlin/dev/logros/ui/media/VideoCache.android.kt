package dev.logros.ui.media

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.isSuccess
import io.ktor.utils.io.jvm.javaio.toInputStream
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

actual class VideoCache actual constructor(private val http: HttpClient, dir: String) {
    private val carpeta = File(dir, "backgrounds")
    private val candado = Mutex()
    private val fallidas = mutableSetOf<String>()

    actual suspend fun localPath(url: String): String? = candado.withLock {
        if (url in fallidas) return@withLock null
        val destino = File(carpeta, sha256(url) + ".mp4")
        try {
            withContext(Dispatchers.IO) {
                if (destino.isFile && destino.length() > 0) return@withContext destino.absolutePath
                descargar(url, destino)
                destino.absolutePath
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            fallidas += url
            null
        }
    }

    private suspend fun descargar(url: String, destino: File) {
        carpeta.mkdirs()
        val temporal = File(carpeta, destino.name + ".part")
        try {
            val respuesta = http.get(url)
            if (!respuesta.status.isSuccess()) error("HTTP ${respuesta.status.value}")
            respuesta.bodyAsChannel().toInputStream().use { entrada ->
                temporal.outputStream().use { salida -> entrada.copyTo(salida) }
            }
            if (!temporal.renameTo(destino)) {
                temporal.copyTo(destino, overwrite = true)
            }
        } finally {
            temporal.delete()
        }
        // Un solo video guardado: se borran los demás (y restos de descargas viejas).
        carpeta.listFiles()?.forEach { if (it.name != destino.name) it.delete() }
    }

    private fun sha256(texto: String): String =
        MessageDigest.getInstance("SHA-256").digest(texto.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
