package dev.logros.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.logros.ui.theme.LogrosColors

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
