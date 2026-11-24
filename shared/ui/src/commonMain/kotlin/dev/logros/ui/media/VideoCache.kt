package dev.logros.ui.media

import io.ktor.client.HttpClient

/**
 * Guarda el video en `<dir>/backgrounds/<sha256(url)>.mp4` una sola vez; al guardar uno nuevo borra
 * los demás. Una descarga fallida no se reintenta durante la sesión (esta instancia).
 */
expect class VideoCache(http: HttpClient, dir: String) {
    /** Ruta local del video, o `null` si la descarga falla. */
    suspend fun localPath(url: String): String?
}
