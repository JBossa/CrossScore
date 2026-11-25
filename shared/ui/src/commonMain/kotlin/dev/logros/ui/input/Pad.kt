package dev.logros.ui.input

import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type

enum class PadAction { BACK, PREV_TAB, NEXT_TAB, SORT, SYNC, PREV_SECTION, NEXT_SECTION, DETAILS }

/**
 * Mando (B, L1, R1, L2, R2, X, Y, Select/Start) y teclado (Esc, RePág, AvPág, Ctrl+RePág/AvPág, F2, F5, F3).
 * Nunca letras ni dígitos: hay campos de texto. Con [ctrl], RePág/AvPág cambian de sección en vez de pestaña.
 */
fun padActionOf(key: Key, ctrl: Boolean = false): PadAction? = when (key) {
    Key.ButtonB, Key.Escape -> PadAction.BACK
    Key.PageUp -> if (ctrl) PadAction.PREV_SECTION else PadAction.PREV_TAB
    Key.PageDown -> if (ctrl) PadAction.NEXT_SECTION else PadAction.NEXT_TAB
    Key.ButtonL1 -> PadAction.PREV_TAB
    Key.ButtonR1 -> PadAction.NEXT_TAB
    Key.ButtonL2 -> PadAction.PREV_SECTION
    Key.ButtonR2 -> PadAction.NEXT_SECTION
    Key.ButtonSelect, Key.ButtonStart, Key.F3 -> PadAction.DETAILS
    Key.ButtonX, Key.F2 -> PadAction.SORT
    Key.ButtonY, Key.F5 -> PadAction.SYNC
    else -> null
}

/** Atiende [PadAction] en KeyDown; [handler] devuelve true si consumió la tecla. */
fun Modifier.onPadAction(handler: (PadAction) -> Boolean): Modifier = onPreviewKeyEvent { e ->
    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
    val action = padActionOf(e.key, e.isCtrlPressed) ?: return@onPreviewKeyEvent false
    handler(action)
}

/**
 * Raíz de la app (burbuja, no preview): las pantallas usan [onPadAction] y lo que consumen no llega aquí; esto solo
 * atiende lo que ninguna pantalla consumió. Consume toda [PadAction], también BACK cuando [onBack] no tiene adónde
 * volver (en Juegos o Cuentas no hace nada) y las que aquí no hacen nada: en Android un botón sin consumir pasa a la
 * traducción del sistema (Generic.kcm: B y Y → atrás, que saca la app; X → DPAD_CENTER, que activaría el botón
 * enfocado). El gesto atrás del sistema no pasa por aquí y conserva su comportamiento.
 *
 * Cambio de sección: uno por pulsación. Un gatillo o Ctrl+AvPág mantenido repite KeyDown sin KeyUp; esas repeticiones
 * se consumen sin volver a llamar a [onSection]. Sin foco no llegan teclas, así que el KeyUp de una pulsación que
 * cambió de pantalla puede perderse: al perder el foco se olvidan las teclas pulsadas. Donde la plataforma dice si un
 * KeyDown es repetición (Android), manda eso.
 */
fun Modifier.onRootPadAction(
    onSync: () -> Unit,
    onBack: () -> Boolean,
    onSection: (Int) -> Unit,
): Modifier = composed {
    // Sobrevive a las recomposiciones (cambiar de sección recompone quien crea este modificador).
    val sectionKeysDown = remember { mutableSetOf<Key>() }
    onFocusChanged { if (!it.hasFocus) sectionKeysDown.clear() }
        .onKeyEvent { e ->
            if (e.type == KeyEventType.KeyUp) {
                sectionKeysDown.remove(e.key)
                return@onKeyEvent false
            }
            if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
            when (val action = padActionOf(e.key, e.isCtrlPressed) ?: return@onKeyEvent false) {
                PadAction.SYNC -> onSync()
                PadAction.BACK -> onBack()
                PadAction.PREV_SECTION, PadAction.NEXT_SECTION -> {
                    val firstPress = e.isRepeatedKeyDown()?.not() ?: (e.key !in sectionKeysDown)
                    sectionKeysDown += e.key
                    if (firstPress) onSection(if (action == PadAction.PREV_SECTION) -1 else 1)
                }
                PadAction.PREV_TAB, PadAction.NEXT_TAB, PadAction.SORT, PadAction.DETAILS -> Unit
            }
            true
        }
}

enum class HintAction { CONFIRM, BACK, TABS, SORT, SYNC, DETAILS }

data class Hint(val action: HintAction, val text: String)

fun hintKeys(action: HintAction, gamepad: Boolean): List<String> = when (action) {
    HintAction.CONFIRM -> if (gamepad) listOf("A") else listOf("Enter")
    HintAction.BACK -> if (gamepad) listOf("B") else listOf("Esc")
    HintAction.TABS -> if (gamepad) listOf("L1", "R1") else listOf("RePág", "AvPág")
    HintAction.SORT -> if (gamepad) listOf("X") else listOf("F2")
    HintAction.SYNC -> if (gamepad) listOf("Y") else listOf("F5")
    HintAction.DETAILS -> if (gamepad) listOf("Select") else listOf("F3")
}
