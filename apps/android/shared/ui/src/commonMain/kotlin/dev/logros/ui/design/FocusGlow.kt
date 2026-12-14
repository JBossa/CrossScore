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
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.relocation.bringIntoView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.logros.ui.theme.Logros
import kotlinx.coroutines.launch

private const val FocusScale = 1.015f
private val GlowBorderWidth = 1.5.dp
/** Lo que el halo del foco sobresale del elemento. */
internal val GlowHaloWidth = 2.5.dp

/**
 * Foco sutil para navegación con mando o teclado: contorno fino y halo suave que no invade la identidad visual del
 * elemento. Si se indica [color] (p. ej., el color de la plataforma), el contorno armoniza con él; sin [color], usa un
 * tono neutro discreto adaptado al tema claro/oscuro. [grow] escala el dibujo sin cambiar las medidas.
 * Debe ir antes de `clickable`/`focusable` en la cadena.
 */
@Composable
fun Modifier.focusGlow(shape: Shape, grow: Boolean = true, color: Color? = null): Modifier {
    var focused by remember { mutableStateOf(false) }
    val palette = Logros.palette
    val base = color ?: if (palette.isDark) Color.White else palette.text
    val line = if (color != null) {
        base.copy(alpha = if (palette.isDark) 0.56f else 0.50f)
    } else {
        base.copy(alpha = if (palette.isDark) 0.44f else 0.34f)
    }
    val halo = if (color != null) {
        base.copy(alpha = if (palette.isDark) 0.11f else 0.08f)
    } else {
        base.copy(alpha = if (palette.isDark) 0.08f else 0.06f)
    }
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
                drawOutline(outline, halo, style = Stroke(GlowHaloWidth.toPx() * 2))
                drawOutline(outline, line, style = Stroke(GlowBorderWidth.toPx()))
            }
        }
}

/**
 * Con el foco, lo que se desplaza a la vista es el elemento con su halo: por defecto solo se trae el elemento y el borde
 * de la vista desplazable recortaría el halo. [horizontal], [top] y [bottom] son el margen que se trae alrededor (más que
 * el halo si el elemento crece al enfocarse, o arriba para que se vea también el título de su sección). Debe ir antes
 * de `clickable`/`focusable` en la cadena. No es `@Composable`: vale en las lambdas de modificadores por elemento.
 */
fun Modifier.bringIntoViewWithHalo(
    horizontal: Dp = 0.dp,
    top: Dp = GlowHaloWidth,
    bottom: Dp = GlowHaloWidth,
): Modifier = this then HaloIntoViewElement(horizontal, top, bottom)

private data class HaloIntoViewElement(val horizontal: Dp, val top: Dp, val bottom: Dp) :
    ModifierNodeElement<HaloIntoViewNode>() {
    override fun create() = HaloIntoViewNode(horizontal, top, bottom)

    override fun update(node: HaloIntoViewNode) {
        node.horizontal = horizontal
        node.top = top
        node.bottom = bottom
    }
}

private class HaloIntoViewNode(var horizontal: Dp, var top: Dp, var bottom: Dp) :
    Modifier.Node(), FocusEventModifierNode, LayoutAwareModifierNode {
    private var size = IntSize.Zero
    private var focused = false
    private var placed = false

    /**
     * Enfocado antes de colocarse por primera vez (el foco inicial de un elemento recién compuesto): aún no hay dónde
     * desplazarse, se trae a la vista al colocarse.
     */
    private var pending = false

    override fun onRemeasured(size: IntSize) {
        this.size = size
    }

    override fun onPlaced(coordinates: LayoutCoordinates) {
        placed = true
        if (pending) {
            pending = false
            bring()
        }
    }

    override fun onDetach() {
        placed = false
        pending = false
    }

    override fun onFocusEvent(focusState: FocusState) {
        val now = focusState.isFocused
        if (now && !focused && isAttached) {
            if (placed) bring() else pending = true
        }
        if (!now) pending = false
        focused = now
    }

    private fun bring() {
        coroutineScope.launch {
            bringIntoView {
                with(requireDensity()) {
                    val h = horizontal.toPx()
                    Rect(-h, -top.toPx(), size.width + h, size.height + bottom.toPx())
                }
            }
        }
    }
}

/**
 * Ensancha el elemento [extra] a cada lado, sobre el margen de su contenedor, sin moverlo. Para una fila desplazable
 * (que recorta en sus bordes) con ese mismo relleno dentro: el halo de su primer y último elemento no se corta y el
 * contenido sigue alineado con lo demás.
 */
internal fun Modifier.widenBy(extra: Dp): Modifier = layout { measurable, constraints ->
    if (!constraints.hasBoundedWidth) {
        val placeable = measurable.measure(constraints)
        return@layout layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
    val e = extra.roundToPx()
    val placeable = measurable.measure(
        constraints.copy(minWidth = constraints.minWidth + 2 * e, maxWidth = constraints.maxWidth + 2 * e),
    )
    layout(placeable.width - 2 * e, placeable.height) { placeable.place(-e, 0) }
}
