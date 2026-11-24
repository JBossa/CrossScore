package dev.logros.ui.nav

import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

sealed interface Dest {
    data object Home : Dest
    data class Profile(val platform: Platform) : Dest
    data object Games : Dest
    data object Accounts : Dest
    data class GameDetail(val key: GameKey) : Dest
    data object LinkRa : Dest
    data object LinkSteam : Dest
    data object LinkPsn : Dest
    data object LinkXbox : Dest
}

/** Pila de destinos; [current] es el tope. */
class Navigator(start: Dest = Dest.Games) {
    private val stack = ArrayDeque<Dest>().apply { addLast(start) }
    private val _current = MutableStateFlow(start)
    val current: StateFlow<Dest> = _current

    val canGoBack: Boolean get() = stack.size > 1

    fun push(d: Dest) {
        stack.addLast(d)
        _current.value = d
    }

    /** Quita el tope; false si ya está en la raíz. */
    fun back(): Boolean {
        if (stack.size <= 1) return false
        stack.removeLast()
        _current.value = stack.last()
        return true
    }

    /** Sustituye el tope por [d] sin apilar (L1/R1 entre perfiles: B vuelve a donde se estaba antes). */
    fun replaceTop(d: Dest) {
        stack.removeLast()
        stack.addLast(d)
        _current.value = d
    }

    /** Deja la pila en [top]. */
    fun switchTo(top: Dest) {
        stack.clear()
        stack.addLast(top)
        _current.value = top
    }
}
