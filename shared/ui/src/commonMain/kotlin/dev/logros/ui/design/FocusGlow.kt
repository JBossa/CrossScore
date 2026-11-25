package dev.logros.ui.design

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import dev.logros.ui.components.FocusBorderWidth
import dev.logros.ui.components.FocusHaloWidth
import dev.logros.ui.theme.Logros

private const val FocusScale = 1.05f

/**
 * Foco visible para el mando: borde de 3 dp con el degradado de acento y halo de 7 dp, solo con foco; con [grow] el
 * elemento crece a 1,05 sin cambiar su tamaño de layout. Debe ir antes de `clickable`/`focusable` en la cadena.
 */
@Composable
fun Modifier.focusGlow(shape: Shape, grow: Boolean = true): Modifier {
    var focused by remember { mutableStateOf(false) }
    val palette = Logros.palette
    val start = palette.accentStart
    val end = palette.accentEnd
    val halo = palette.focusHalo
    // Sin crecer (halo de las pantallas viejas, filas de listas) no hace falta ni capa ni animación.
    val grown = if (grow) {
        val scale by animateFloatAsState(if (focused) FocusScale else 1f, tween(120))
        Modifier.graphicsLayer { scaleX = scale; scaleY = scale }
    } else {
        Modifier
    }
    return this
        .then(grown)
        .onFocusChanged { focused = it.isFocused }
        .drawWithContent {
            drawContent()
            if (focused) {
                val outline = shape.createOutline(size, layoutDirection, this)
                // Los trazos se centran en el contorno: se duplica el ancho para que lo visible sea el pedido.
                drawOutline(outline, halo, style = Stroke(FocusHaloWidth.toPx() * 2))
                drawOutline(
                    outline,
                    Brush.linearGradient(listOf(start, end)),
                    style = Stroke(FocusBorderWidth.toPx() * 2),
                )
            }
        }
}
