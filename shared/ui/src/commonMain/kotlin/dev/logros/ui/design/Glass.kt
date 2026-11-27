package dev.logros.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PanelShape

/** Superficie de vidrio: relleno translúcido y borde fino; la sombra solo en modo claro. */
@Composable
fun Modifier.glass(shape: Shape = PanelShape): Modifier {
    val p = Logros.palette
    return this
        .then(
            // Sin recortar: lo que asoma del vidrio (el halo de foco de un elemento junto al borde) se ve entero.
            if (p.isDark) Modifier else Modifier.shadow(8.dp, shape, clip = false, ambientColor = p.shadow, spotColor = p.shadow),
        )
        .background(p.surface, shape)
        .border(1.dp, p.border, shape)
}

@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    shape: Shape = PanelShape,
    padding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.glass(shape).padding(padding), content = content)
}
