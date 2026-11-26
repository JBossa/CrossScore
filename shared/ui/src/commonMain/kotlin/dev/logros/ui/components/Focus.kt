package dev.logros.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.logros.ui.design.focusGlow
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.delay

val FocusBorderWidth: Dp = 3.dp
val FocusHaloWidth: Dp = 7.dp

/**
 * Foco visible para el mando (borde con degradado y halo, sin crecer), solo con foco.
 * Debe ir antes de `clickable`/`focusable` en la cadena para observar su foco.
 */
@Composable
fun Modifier.focusHalo(shape: Shape): Modifier = focusGlow(shape, grow = false)

/**
 * Si algo de la ventana tiene el foco; lo provee el armazón (`AppShell`). Las pantallas que devuelven el foco por
 * su cuenta solo actúan cuando nada lo tiene, para no quitárselo, por ejemplo, a la barra lateral. Null sin armazón
 * (pruebas de una pantalla sola): entonces cada pantalla mira solo su propio foco.
 */
val LocalWindowHasFocus = staticCompositionLocalOf<State<Boolean>?> { null }

/** Foco inicial de una pantalla: pide el foco de [requester] en cuanto esté enlazado (reintenta unos frames). */
@Composable
fun InitialFocus(requester: FocusRequester, key: Any? = Unit) {
    LaunchedEffect(requester, key) {
        repeat(40) {
            if (runCatching { requester.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
            delay(50)
        }
    }
}
