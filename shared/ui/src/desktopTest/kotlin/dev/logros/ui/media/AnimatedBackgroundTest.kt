package dev.logros.ui.media

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class AnimatedBackgroundTest {
    @Test fun sinVideoNiImagenMuestraElDegradado() = runComposeUiTest {
        setContent { AnimatedBackground(videoUrl = null, imageUrl = null, cache = null) }
        onNodeWithTag("background-gradient").assertExists()
    }

    @Test fun conLaDescargaFallidaQuedaLaImagen() = runComposeUiTest {
        val n = intArrayOf(0)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val http = HttpClient(MockEngine { n[0]++; respondError(HttpStatusCode.NotFound) })
        val dir = Files.createTempDirectory("logros-fondo").toFile()
        try {
            val cache = VideoCache(http, dir.absolutePath, scope)
            setContent { AnimatedBackground("https://cdn.test/v.mp4", "https://cdn.test/i.jpg", cache) }
            waitUntil(timeoutMillis = 10_000) { n[0] > 0 }
            repeat(5) { mainClock.advanceTimeBy(200); waitForIdle() }
            onNodeWithTag("background-image").assertExists()
            onNodeWithTag("background-video").assertDoesNotExist()
            assertEquals(1, n[0])
        } finally {
            scope.cancel()
            http.close()
            dir.deleteRecursively()
        }
    }

    // Al cerrar la ventana de escritorio se apaga el video: no se descarga ni se crea reproductor; queda la imagen.
    @Test fun conElVideoApagadoNiSeDescargaNiSeReproduce() = runComposeUiTest {
        val n = intArrayOf(0)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val http = HttpClient(MockEngine { n[0]++; respondError(HttpStatusCode.NotFound) })
        val dir = Files.createTempDirectory("logros-fondo").toFile()
        try {
            val cache = VideoCache(http, dir.absolutePath, scope)
            setContent {
                CompositionLocalProvider(LocalBackgroundVideoEnabled provides false) {
                    AnimatedBackground("https://cdn.test/v.mp4", "https://cdn.test/i.jpg", cache)
                }
            }
            // Con el video encendido la descarga sale enseguida (ver la prueba anterior); aquí no debe salir.
            runCatching { waitUntil(timeoutMillis = 2_000) { n[0] > 0 } }
            onNodeWithTag("background-image").assertExists()
            onNodeWithTag("background-video").assertDoesNotExist()
            assertEquals(0, n[0])
        } finally {
            scope.cancel()
            http.close()
            dir.deleteRecursively()
        }
    }
}
