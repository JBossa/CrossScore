package dev.logros.desktop

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import dev.logros.data.sync.SyncEngine
import dev.logros.ui.AppRoot
import dev.logros.ui.di.desktopModule
import dev.logros.ui.di.sharedModule
import kotlinx.coroutines.delay
import org.koin.core.context.startKoin
import org.koin.mp.KoinPlatform
import java.awt.Dimension
import kotlin.time.Duration.Companion.hours

fun main() {
    startKoin { modules(sharedModule, desktopModule()) }
    application {
        Window(
            onCloseRequest = ::exitApplication,
            title = "logros",
            state = rememberWindowState(size = DpSize(1280.dp, 720.dp)),
        ) {
            window.minimumSize = Dimension(1280, 720)
            // Sincroniza al abrir y luego cada 2 h mientras la ventana siga abierta.
            LaunchedEffect(Unit) {
                val engine = KoinPlatform.getKoin().get<SyncEngine>()
                while (true) {
                    engine.syncAll()
                    delay(2.hours)
                }
            }
            AppRoot()
        }
    }
}
