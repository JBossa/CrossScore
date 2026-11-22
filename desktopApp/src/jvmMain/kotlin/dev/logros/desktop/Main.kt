package dev.logros.desktop

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import dev.logros.ui.App
import java.awt.Dimension

fun main() = application {
    Window(
        onCloseRequest = ::exitApplication,
        title = "logros",
        state = rememberWindowState(size = DpSize(1280.dp, 720.dp)),
    ) {
        window.minimumSize = Dimension(1280, 720)
        App()
    }
}
