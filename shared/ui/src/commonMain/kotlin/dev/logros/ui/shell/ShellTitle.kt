package dev.logros.ui.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember

/**
 * Títulos que las pantallas ponen en la barra superior en lugar del de la sección. Gana el último en entrar; al salir
 * de composición cada pantalla quita el suyo (aunque otra ya haya entrado).
 */
@Stable
class ShellTitleState {
    private class Entry(val owner: Any, val text: String)

    private val entries = mutableStateListOf<Entry>()

    /** El título fijado por una pantalla, o null si ninguna lo fijó. */
    val current: String? get() = entries.lastOrNull()?.text

    internal fun set(owner: Any, text: String) {
        entries.removeAll { it.owner === owner }
        entries.add(Entry(owner, text))
    }

    internal fun release(owner: Any) {
        entries.removeAll { it.owner === owner }
    }
}

/** Lo provee `AppShell`; null fuera del armazón (pruebas de una pantalla sola). */
val LocalShellTitle = compositionLocalOf<ShellTitleState?> { null }

/** Sustituye el título de la barra superior por [text] mientras esta llamada está en composición. */
@Composable
fun ShellTitle(text: String?) {
    val state = LocalShellTitle.current ?: return
    val owner = remember { Any() }
    DisposableEffect(state, text) {
        if (text != null) state.set(owner, text) else state.release(owner)
        onDispose { state.release(owner) }
    }
}
