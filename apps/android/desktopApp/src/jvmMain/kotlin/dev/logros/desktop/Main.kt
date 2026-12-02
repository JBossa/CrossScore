package dev.logros.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import dev.logros.core.rust.RustCore
import dev.logros.data.settings.UserPreferencesRepository
import dev.logros.data.sync.SyncEngine
import dev.logros.ui.AppRoot
import dev.logros.ui.di.desktopModule
import dev.logros.ui.di.sharedModule
import dev.logros.ui.media.BackgroundVideo
import dev.logros.ui.media.LocalBackgroundVideoEnabled
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import org.koin.core.context.startKoin
import org.koin.mp.KoinPlatform
import java.awt.Dimension
import kotlin.time.Duration.Companion.minutes

fun main() {
    val koin = startKoin { modules(sharedModule, desktopModule()) }.koin
    application {
        var closing by remember { mutableStateOf(false) }
        // La ventana, desde dentro de su contenido: al cerrar se oculta antes de esperar a los reproductores.
        var mainWindow by remember { mutableStateOf<java.awt.Window?>(null) }
        Window(
            onCloseRequest = {
                // Al cerrar, primero se apaga el video de fondo (no se crea ningún reproductor más) y se espera a que
                // los que hay queden parados y liberados; luego se cierra el core en Rust y se sale. Salir con un
                // fotograma a medio leer tumba la JVM en NativeVideoPlayer.dll.
                closing = true
                mainWindow?.isVisible = false
                if (!BackgroundVideo.releaseAll()) {
                    System.err.println("logros: los reproductores de video no terminaron de liberarse a tiempo")
                }
                try {
                    koin.get<RustCore>().close()
                } finally {
                    exitApplication()
                }
            },
            title = "logros",
            state = rememberWindowState(size = DpSize(1280.dp, 720.dp)),
        ) {
            window.minimumSize = Dimension(1280, 720)
            mainWindow = window
            // Al abrir la app solo sincroniza automáticamente si el intervalo no es MANUAL; en MANUAL el usuario
            // dispara la sincronización con F5 / Y. Cambiar el intervalo reprograma la espera de inmediato.
            LaunchedEffect(Unit) {
                val koin = KoinPlatform.getKoin()
                val engine = koin.get<SyncEngine>()
                val prefs = koin.get<UserPreferencesRepository>()
                var initialHandled = false
                prefs.syncInterval.collectLatest { interval ->
                    val isInitial = !initialHandled
                    initialHandled = true
                    val minutes = interval.minutes ?: return@collectLatest
                    if (isInitial) engine.syncAll()
                    while (true) {
                        delay(minutes.minutes)
                        engine.syncAll()
                    }
                }
            }
            CompositionLocalProvider(LocalBackgroundVideoEnabled provides !closing) { AppRoot() }
        }
    }
}
