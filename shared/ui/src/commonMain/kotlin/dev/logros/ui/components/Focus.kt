package dev.logros.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.staticCompositionLocalOf
import dev.logros.ui.theme.LogrosColors
import kotlinx.coroutines.delay

val FocusBorderWidth: Dp = 3.dp
val FocusHaloWidth: Dp = 7.dp

/**
 * Foco visible para el mando: borde blanco de 3 dp y halo azul de 7 dp, solo con foco.
 * Debe ir antes de `clickable`/`focusable` en la cadena para observar su foco.
 */
@Composable
fun Modifier.focusHalo(shape: Shape): Modifier {
    var focused by remember { mutableStateOf(false) }
    return this
        .onFocusChanged { focused = it.isFocused }
        .drawWithContent {
            drawContent()
            if (focused) {
                val outline = shape.createOutline(size, layoutDirection, this)
                // Los trazos se centran en el contorno: se duplica el ancho para que lo visible sea el pedido.
                drawOutline(outline, LogrosColors.FocusHalo, style = Stroke(FocusHaloWidth.toPx() * 2))
                drawOutline(outline, LogrosColors.FocusRing, style = Stroke(FocusBorderWidth.toPx() * 2))
            }
        }
}

/**
 * Si algo de la ventana tiene el foco; lo provee el armazón (`AppShell`). Las pantallas que devuelven el foco por
 * su cuenta solo actúan cuando nada lo tiene, para no quitárselo, por ejemplo, al riel. Null sin armazón (pruebas de
 * una pantalla sola): entonces cada pantalla mira solo su propio foco.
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
