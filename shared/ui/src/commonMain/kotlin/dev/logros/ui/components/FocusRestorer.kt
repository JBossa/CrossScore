package dev.logros.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.delay

/**
 * Último elemento enfocado de una pantalla (id y posición en su orden de navegación). Puede vivir fuera de la
 * pantalla (en `AppContent`) para que, al volver con B de un juego o de un perfil, el foco vuelva a donde estaba.
 */
class FocusMemory {
    var id: String? = null
        internal set
    var index: Int = 0
        internal set

    /** Olvida lo recordado: la próxima vez la pantalla usa su foco inicial de siempre. */
    fun clear() {
        id = null
        index = 0
    }
}

/**
 * Foco de una pantalla para el mando, común a Inicio, perfil y detalle de juego:
 * - [initial]: foco inicial, una sola vez; lo recordado en [memory] si sigue en pantalla, si no el preferido.
 *   Reintenta unos frames mientras el destino aún no está enlazado.
 * - [restore]: si nada tiene el foco (lo enfocado desapareció), lo devuelve al mismo elemento por id, al que ocupa
 *   su posición, o a un respaldo.
 *
 * Nunca quita el foco: solo actúa cuando nada de la ventana ([LocalWindowHasFocus]) o, sin armazón, nada de la
 * pantalla lo tiene. La raíz de la pantalla lleva [rootModifier] y cada elemento enfocable [item].
 */
@Stable
class FocusRestorer internal constructor(
    val memory: FocusMemory,
    private val windowFocus: State<Boolean>?,
) {
    private val requesters = mutableMapOf<String, FocusRequester>()
    private var screenFocused by mutableStateOf(false)

    /** Ya se resolvió el foco inicial (con o sin éxito): a partir de ahí solo se restaura. */
    var initialDone: Boolean = false
        private set

    fun requester(id: String): FocusRequester = requesters.getOrPut(id) { FocusRequester() }

    /** Para la raíz de la pantalla: sabe si algo de ella tiene el foco. */
    val rootModifier: Modifier = Modifier.onFocusChanged { screenFocused = it.hasFocus }

    /** Enlaza el elemento [id] (posición [index] en el orden de navegación) y lo recuerda cuando recibe el foco. */
    fun item(id: String, index: Int): Modifier = Modifier
        .focusRequester(requester(id))
        .onFocusChanged {
            if (it.hasFocus) {
                memory.id = id
                memory.index = index
            }
        }

    /** Nada de la ventana (sin armazón: nada de la pantalla) tiene el foco. */
    fun nothingFocused(): Boolean = !(windowFocus?.value ?: screenFocused)

    fun request(id: String): Boolean = request(requester(id))

    fun request(r: FocusRequester): Boolean = runCatching { r.requestFocus() }.getOrDefault(false)

    /** A dónde devolver el foco: el recordado si sigue en [ids]; si no, el de su misma posición (acotada). */
    fun target(ids: List<String>): String? {
        if (ids.isEmpty()) return null
        return memory.id?.takeIf { it in ids } ?: ids[memory.index.coerceIn(0, ids.lastIndex)]
    }

    /**
     * Foco inicial (una sola vez): lo recordado si sigue en [ids], si no [preferred]; sin ninguno, [fallback].
     * [focus] enfoca un id (puede, por ejemplo, desplazar una lista perezosa y devolver false para reintentar).
     */
    suspend fun initial(
        ids: List<String>,
        preferred: String?,
        focus: (String) -> Boolean = ::request,
        fallback: () -> Boolean = { false },
    ) {
        if (initialDone) return
        val id = memory.id?.takeIf { it in ids } ?: preferred
        repeat(40) {
            if (if (id != null) focus(id) else fallback()) {
                initialDone = true
                return
            }
            delay(50)
        }
        initialDone = true
    }

    /**
     * Restauración: si nada tiene el foco, lo lleva a [target] de [ids] (o a [fallback] si no hay ninguno).
     * Se rinde en cuanto algo tiene el foco o [abort] lo pide; reintenta ~1 s.
     */
    suspend fun restore(
        ids: List<String>,
        focus: (String) -> Boolean = ::request,
        fallback: () -> Boolean = { false },
        abort: () -> Boolean = { false },
    ) {
        repeat(20) {
            delay(50)
            if (abort() || !nothingFocused()) return
            val id = target(ids)
            if (if (id != null) focus(id) else fallback()) return
        }
    }
}

/** [FocusRestorer] de la pantalla; con [memory] externa recuerda el foco aunque la pantalla salga de composición. */
@Composable
fun rememberFocusRestorer(memory: FocusMemory? = null): FocusRestorer {
    val window = LocalWindowHasFocus.current
    val own = remember { FocusMemory() }
    val mem = memory ?: own
    return remember(mem, window) { FocusRestorer(mem, window) }
}
