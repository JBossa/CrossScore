package dev.logros.ui.design

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import dev.logros.ui.theme.Logros

/** Fondo de la app: color liso con una trama de puntos (14 dp de separación, 1 dp de radio). */
@Composable
fun LogrosBackground(modifier: Modifier = Modifier) {
    val p = Logros.palette
    Canvas(modifier.fillMaxSize()) {
        drawRect(p.background)
        val step = 14.dp.toPx()
        val radius = 1.dp.toPx()
        var y = step / 2
        while (y < size.height) {
            var x = step / 2
            while (x < size.width) {
                drawCircle(p.dots, radius, Offset(x, y))
                x += step
            }
            y += step
        }
    }
}
