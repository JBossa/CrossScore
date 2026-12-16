package dev.logros.ui.media

import android.content.Context
import android.graphics.Bitmap
import coil3.ImageLoader
import coil3.network.ktor3.KtorNetworkFetcherFactory
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.size.Scale
import coil3.toBitmap
import io.ktor.client.HttpClient
import kotlinx.coroutines.withTimeoutOrNull

class WidgetImages(private val context: Context, http: HttpClient) {
    private val loader = ImageLoader.Builder(context).components { add(KtorNetworkFetcherFactory(http)) }.build()

    /**
     * La imagen para un hueco de [width]×[height] px, o null si no hay o no carga a tiempo: sin red, el widget se publica
     * igual con los datos locales. Con [fit] cabe entera (un logo); sin él, lo cubre.
     */
    suspend fun load(url: String?, width: Int, height: Int, fit: Boolean = false): Bitmap? {
        if (width <= 0 || height <= 0) return null
        val source = url?.trim()?.let { if (it.startsWith("//")) "https:$it" else it } ?: return null
        if (!source.startsWith("https://")) return null
        return withTimeoutOrNull(6_000) {
            val request = ImageRequest.Builder(context).data(source).size(width, height)
                .scale(if (fit) Scale.FIT else Scale.FILL).allowHardware(false).build()
            loader.execute(request).image?.toBitmap()
        }
    }
}
