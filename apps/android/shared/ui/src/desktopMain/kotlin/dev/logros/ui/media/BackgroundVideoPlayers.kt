package dev.logros.ui.media

import io.github.kdroidfilter.composemediaplayer.VideoPlayerState
import io.github.kdroidfilter.composemediaplayer.createVideoPlayerState
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Reproductores del fondo animado en escritorio: lleva la cuenta de los vivos y los libera fuera del hilo de AWT.
 *
 * Compose Media Player 0.11.4 en Windows: `dispose()` llamado desde el hilo de AWT (donde la composición suelta lo
 * que sale de ella) no espera al lector de fotogramas. Cancela su Job y espera solo mientras `isActive`, que pasa a
 * false en cuanto se cancela; así que cierra el lector nativo (CloseMedia deja `pSourceReader` en null) y destruye la
 * instancia mientras un hilo de Dispatchers.Default sigue dentro de `nReadVideoFrame`: EXCEPTION_ACCESS_VIOLATION en
 * NativeVideoPlayer.dll (hs_err_pid32388). Desde cualquier otro hilo sí hace `join()` (con tope de 500 ms). Por eso
 * aquí `dispose()` corre siempre en un hilo propio, de uno en uno, y el cierre de la ventana espera a que acaben
 * ([releaseAll]).
 */
class BackgroundVideoPlayers internal constructor(private val factory: () -> VideoPlayerState) {
    // Por identidad: dos reproductores distintos nunca cuentan como el mismo.
    private val live: MutableSet<VideoPlayerState> =
        Collections.synchronizedSet(Collections.newSetFromMap(IdentityHashMap()))

    // Un solo hilo (las liberaciones van en orden) que se apaga tras unos segundos sin trabajo.
    private val worker = ThreadPoolExecutor(1, 1, 5, TimeUnit.SECONDS, LinkedBlockingQueue()) { task ->
        Thread(task, "logros-video-release").apply { isDaemon = true }
    }.apply { allowCoreThreadTimeOut(true) }

    /** Reproductores creados y aún sin liberar. */
    val liveCount: Int get() = live.size

    internal fun create(): VideoPlayerState = factory().also { live += it }

    /** Encola la liberación de [state] (lo para y suelta el reproductor nativo); si ya estaba liberado, nada. */
    internal fun release(state: VideoPlayerState) {
        if (live.remove(state)) worker.execute {
            runCatching { state.dispose() }.onFailure { System.err.println("logros: no se pudo liberar un reproductor de video") }
        }
    }

    /**
     * Para y libera todos los reproductores vivos y espera, como mucho [timeout], a que terminen esas liberaciones y
     * las que ya estaban en curso. Devuelve false si se agotó el tiempo (las liberaciones siguen en su hilo).
     */
    fun releaseAll(timeout: Duration = 3.seconds): Boolean {
        synchronized(live) { live.toList() }.forEach(::release)
        return try {
            worker.submit {}.get(timeout.inWholeMilliseconds, TimeUnit.MILLISECONDS)
            true
        } catch (_: TimeoutException) {
            false
        }
    }
}

/** Los reproductores del fondo animado de la app. Al cerrar la ventana: `BackgroundVideo.releaseAll()`. */
val BackgroundVideo = BackgroundVideoPlayers { createVideoPlayerState(audioMode = BackgroundAudioMode) }

internal actual fun createBackgroundVideoPlayer(): VideoPlayerState = BackgroundVideo.create()

internal actual fun releaseBackgroundVideoPlayer(state: VideoPlayerState) = BackgroundVideo.release(state)
