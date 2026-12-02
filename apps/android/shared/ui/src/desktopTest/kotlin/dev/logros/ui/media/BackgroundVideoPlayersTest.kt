package dev.logros.ui.media

import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import io.github.kdroidfilter.composemediaplayer.PreviewableVideoPlayerState
import io.github.kdroidfilter.composemediaplayer.VideoPlayerState
import java.awt.EventQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalTestApi::class)
class BackgroundVideoPlayersTest {
    /** Reproductor de mentira: cuenta las liberaciones y apunta en qué hilo ocurrieron. */
    private class FakePlayer(private val onDispose: () -> Unit = {}) :
        VideoPlayerState by PreviewableVideoPlayerState() {
        val disposals = AtomicInteger(0)

        @Volatile var disposeThread: Thread? = null

        @Volatile var disposedOnAwt: Boolean? = null

        override fun dispose() {
            disposeThread = Thread.currentThread()
            disposedOnAwt = EventQueue.isDispatchThread()
            onDispose()
            disposals.incrementAndGet()
        }
    }

    // El caso del hs_err_pid32388: la composición de escritorio suelta el reproductor desde el hilo de AWT, y ahí el
    // dispose() de Compose Media Player no espera al lector de fotogramas.
    @Test fun liberarDesdeElHiloDeAwtNoLlamaADisposeEnEseHilo() {
        val fake = FakePlayer()
        val players = BackgroundVideoPlayers { fake }
        EventQueue.invokeAndWait { players.release(players.create()) }
        assertTrue(players.releaseAll())
        assertEquals(1, fake.disposals.get())
        assertEquals(false, fake.disposedOnAwt)
    }

    @Test fun releaseAllParaLosVivosYEsperaAQueTerminen() {
        val fakes = List(2) { FakePlayer(onDispose = { Thread.sleep(150) }) }
        val pending = ArrayDeque(fakes)
        val players = BackgroundVideoPlayers { pending.removeFirst() }
        repeat(2) { players.create() }
        assertEquals(2, players.liveCount)

        assertTrue(players.releaseAll())

        assertEquals(listOf(1, 1), fakes.map { it.disposals.get() })
        assertEquals(0, players.liveCount)
    }

    @Test fun releaseAllEsperaTambienLasLiberacionesYaEnCurso() {
        val fake = FakePlayer(onDispose = { Thread.sleep(200) })
        val players = BackgroundVideoPlayers { fake }
        players.release(players.create())

        assertTrue(players.releaseAll())

        assertEquals(1, fake.disposals.get())
    }

    @Test fun unReproductorSeLiberaUnaSolaVez() {
        val fake = FakePlayer()
        val players = BackgroundVideoPlayers { fake }
        val state = players.create()
        players.release(state)
        players.release(state)
        assertTrue(players.releaseAll())
        assertEquals(1, fake.disposals.get())
    }

    @Test fun releaseAllTieneTopeYNoSeQuedaColgado() {
        val gate = CountDownLatch(1)
        val fake = FakePlayer(onDispose = { gate.await() })
        val players = BackgroundVideoPlayers { fake }
        players.create()

        assertFalse(players.releaseAll(100.milliseconds))

        gate.countDown()
        assertTrue(players.releaseAll())
        assertEquals(1, fake.disposals.get())
    }

    @Test fun elReproductorQueSaleDeLaComposicionSeLiberaEnOtroHilo() = runComposeUiTest {
        val fake = FakePlayer()
        val players = BackgroundVideoPlayers { fake }
        var show by mutableStateOf(true)
        var compositionThread: Thread? = null
        setContent {
            SideEffect { compositionThread = Thread.currentThread() }
            if (show) rememberVideoPlayer(players::create, players::release)
        }
        waitForIdle()
        assertEquals(1, players.liveCount)

        show = false
        waitForIdle()

        assertEquals(0, players.liveCount)
        assertTrue(players.releaseAll())
        assertEquals(1, fake.disposals.get())
        assertNotNull(fake.disposeThread)
        assertNotEquals(compositionThread, fake.disposeThread)
    }
}
