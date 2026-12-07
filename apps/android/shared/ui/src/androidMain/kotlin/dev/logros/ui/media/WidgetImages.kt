package dev.logros.ui.media

import android.content.Context
import android.graphics.Bitmap
import coil3.ImageLoader
import coil3.network.ktor3.KtorNetworkFetcherFactory
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import io.ktor.client.HttpClient
import kotlinx.coroutines.withTimeoutOrNull

class WidgetImages(private val context: Context, http: HttpClient) {
    private val loader = ImageLoader.Builder(context).components { add(KtorNetworkFetcherFactory(http)) }.build()

    suspend fun thumbnail(url: String?): Bitmap? {
        if (url == null || !url.startsWith("https://")) return null
        // Un fallo de red no retrasa la publicación de los datos locales del widget.
        return withTimeoutOrNull(1_200) {
            val request = ImageRequest.Builder(context).data(url).size(96, 96).allowHardware(false).build()
            loader.execute(request).image?.toBitmap()
        }
    }
}
