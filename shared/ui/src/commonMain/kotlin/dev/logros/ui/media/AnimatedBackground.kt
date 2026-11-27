package dev.logros.ui.media

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.compose.AsyncImage
import io.github.kdroidfilter.composemediaplayer.AudioMode
import io.github.kdroidfilter.composemediaplayer.InitialPlayerState
import io.github.kdroidfilter.composemediaplayer.InterruptionMode
import io.github.kdroidfilter.composemediaplayer.VideoPlayerState
import io.github.kdroidfilter.composemediaplayer.VideoPlayerSurface
import io.github.vinceglb.filekit.PlatformFile
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

private val Degradado = Brush.verticalGradient(
    listOf(Color(0xFFB3122E), Color(0xFF4A0A16), Color(0xFF14151A)),
)

/**
 * Interruptor del video de fondo. Con false, [AnimatedBackground] no compone la capa de video (ni descarga ni crea
 * reproductor): queda la imagen o el degradado. La app de escritorio lo apaga al cerrar la ventana.
 */
val LocalBackgroundVideoEnabled = compositionLocalOf { true }

// Mezcla con otras apps: sin foco de audio ni bloqueo de suspensión (en Android, DoNotMix pide AUDIOFOCUS_GAIN al
// reproducir aunque el volumen sea 0, y pararía la música del usuario o congelaría el fondo al perderlo).
internal val BackgroundAudioMode = AudioMode(interruptionMode = InterruptionMode.MixWithOthers)

/** Crea el reproductor de la capa de video (silenciado; ver [BackgroundAudioMode]). */
internal expect fun createBackgroundVideoPlayer(): VideoPlayerState

/**
 * Para y suelta un reproductor de [createBackgroundVideoPlayer]. Lo llama la composición, en el hilo de UI, cuando la
 * capa de video sale de ella; cada plataforma decide en qué hilo corre el `dispose()` del reproductor.
 */
internal expect fun releaseBackgroundVideoPlayer(state: VideoPlayerState)

/**
 * Reproductor ligado a la composición: se crea con [create] al entrar y se suelta con [release] al salir (o si la
 * composición se descarta). La composición avisa en el hilo de UI.
 */
@Composable
internal fun rememberVideoPlayer(
    create: () -> VideoPlayerState = ::createBackgroundVideoPlayer,
    release: (VideoPlayerState) -> Unit = ::releaseBackgroundVideoPlayer,
): VideoPlayerState = remember { VideoPlayerHolder(create(), release) }.state

private class VideoPlayerHolder(
    val state: VideoPlayerState,
    private val release: (VideoPlayerState) -> Unit,
) : RememberObserver {
    override fun onRemembered() = Unit
    override fun onForgotten() = release(state)
    override fun onAbandoned() = release(state)
}

/**
 * Fondo animado: muestra [imageUrl] (o un degradado si no hay) y, cuando [cache] ya tiene el video de
 * [videoUrl] en disco, lo reproduce encima, silenciado, en bucle y recortado. Con [cache] o [videoUrl]
 * nulos solo queda la imagen o el degradado; igual con [LocalBackgroundVideoEnabled] apagado. Si la descarga falla o
 * el reproductor da error, también: el video se descarta para el resto de la sesión, sin reintentos. [gradient]
 * sustituye al degradado por defecto.
 */
@Composable
fun AnimatedBackground(
    videoUrl: String?,
    imageUrl: String?,
    cache: VideoCache?,
    modifier: Modifier = Modifier,
    gradient: Brush? = null,
) {
    Box(modifier) {
        if (imageUrl != null) {
            AsyncImage(
                model = imageUrl,
                contentDescription = null,
                modifier = Modifier.fillMaxSize().testTag("background-image"),
                contentScale = ContentScale.Crop,
            )
        } else {
            Box(Modifier.fillMaxSize().testTag("background-gradient").background(gradient ?: Degradado))
        }
        if (videoUrl != null && cache != null && LocalBackgroundVideoEnabled.current) VideoLayer(videoUrl, cache)
    }
}

@Composable
private fun VideoLayer(videoUrl: String, cache: VideoCache) {
    var path by remember(videoUrl) { mutableStateOf<String?>(null) }
    // Error del reproductor: se quita la capa de video (queda la imagen o el degradado) sin reintentar.
    var failed by remember(videoUrl) { mutableStateOf(false) }
    LaunchedEffect(videoUrl, cache) { path = cache.localPath(videoUrl) }
    val local = path ?: return
    // Al salir de la composición (también al fallar), rememberVideoPlayer suelta el reproductor.
    if (failed) return

    val state = rememberVideoPlayer()
    var visible by remember(local) { mutableStateOf(false) }

    val lifecycle = LocalLifecycleOwner.current.lifecycle

    LaunchedEffect(local) {
        state.volume = 0f
        state.loop = true
        // Si la descarga termina con la app en segundo plano, se abre en pausa y arranca al volver.
        val inicial = if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            InitialPlayerState.PLAY
        } else {
            InitialPlayerState.PAUSE
        }
        state.openFile(PlatformFile(local), inicial)
    }
    LaunchedEffect(state) {
        snapshotFlow { state.isPlaying }.first { it }
        visible = true
    }
    // El error no siempre es estado observable (en Windows es un campo simple): se consulta cada medio segundo.
    // Sin stop(): con failed la capa sale de la composición y la liberación ya para el reproductor (en escritorio,
    // stop() lanza llamadas nativas asíncronas que podrían cruzarse con ella).
    LaunchedEffect(state) {
        while (state.error == null) delay(500)
        cache.reportPlaybackFailure(videoUrl)
        failed = true
    }

    DisposableEffect(lifecycle, state) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> state.pause()
                Lifecycle.Event.ON_RESUME -> if (state.hasMedia) state.play()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        // Sin pause() al salir: la liberación ya para el reproductor, y en escritorio pause() lanza una llamada nativa
        // asíncrona que podría cruzarse con ella.
        onDispose { lifecycle.removeObserver(observer) }
    }

    // La superficie solo se muestra cuando ya hay imagen en movimiento; antes se ve la imagen/degradado.
    if (visible) {
        VideoPlayerSurface(
            playerState = state,
            modifier = Modifier.fillMaxSize().testTag("background-video"),
            contentScale = ContentScale.Crop,
        )
    }
}
