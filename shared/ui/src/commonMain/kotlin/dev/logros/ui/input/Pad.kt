package dev.logros.ui.input

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type

enum class PadAction { BACK, PREV_TAB, NEXT_TAB, SORT, SYNC }

/** Mando (B, L1, R1, X, Y) y teclado (Esc, RePág, AvPág, F2, F5). Nunca letras ni dígitos: hay campos de texto. */
fun padActionOf(key: Key): PadAction? = when (key) {
    Key.ButtonB, Key.Escape -> PadAction.BACK
    Key.ButtonL1, Key.PageUp -> PadAction.PREV_TAB
    Key.ButtonR1, Key.PageDown -> PadAction.NEXT_TAB
    Key.ButtonX, Key.F2 -> PadAction.SORT
    Key.ButtonY, Key.F5 -> PadAction.SYNC
    else -> null
}

/** Atiende [PadAction] en KeyDown; [handler] devuelve true si consumió la tecla. */
fun Modifier.onPadAction(handler: (PadAction) -> Boolean): Modifier = onPreviewKeyEvent { e ->
    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
    val action = padActionOf(e.key) ?: return@onPreviewKeyEvent false
    handler(action)
}

/**
 * Raíz de la app (burbuja, no preview): las pantallas usan [onPadAction] y lo que consumen no llega aquí; esto solo
 * atiende lo que ninguna pantalla consumió. Consume toda [PadAction], también BACK cuando [onBack] no tiene adónde
 * volver (en Juegos o Cuentas no hace nada) y las que aquí no hacen nada: en Android un botón sin consumir pasa a la
 * traducción del sistema (Generic.kcm: B y Y → atrás, que saca la app; X → DPAD_CENTER, que activaría el botón
 * enfocado). El gesto atrás del sistema no pasa por aquí y conserva su comportamiento.
 */
fun Modifier.onRootPadAction(onSync: () -> Unit, onBack: () -> Boolean): Modifier = onKeyEvent { e ->
    if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
    when (padActionOf(e.key) ?: return@onKeyEvent false) {
        PadAction.SYNC -> onSync()
        PadAction.BACK -> onBack()
        PadAction.PREV_TAB, PadAction.NEXT_TAB, PadAction.SORT -> Unit
    }
    true
}

enum class HintAction { CONFIRM, BACK, TABS, SORT, SYNC }

data class Hint(val action: HintAction, val text: String)

fun hintKeys(action: HintAction, gamepad: Boolean): List<String> = when (action) {
    HintAction.CONFIRM -> if (gamepad) listOf("A") else listOf("Enter")
    HintAction.BACK -> if (gamepad) listOf("B") else listOf("Esc")
    HintAction.TABS -> if (gamepad) listOf("L1", "R1") else listOf("RePág", "AvPág")
    HintAction.SORT -> if (gamepad) listOf("X") else listOf("F2")
    HintAction.SYNC -> if (gamepad) listOf("Y") else listOf("F5")
}
