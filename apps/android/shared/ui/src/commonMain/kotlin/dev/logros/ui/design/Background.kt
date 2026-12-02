package dev.logros.ui.design

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import dev.logros.ui.theme.Logros

/** Fondo de la app: color liso con dos resplandores radiales suaves del acento, arriba a la izquierda y arriba a la derecha. */
@Composable
fun LogrosBackground(modifier: Modifier = Modifier) {
    val p = Logros.palette
    Canvas(modifier.fillMaxSize()) {
        drawRect(p.background)
        val radius = size.maxDimension * 0.55f
        for (x in listOf(0f, size.width)) {
            val center = Offset(x, 0f)
            drawRect(
                Brush.radialGradient(listOf(p.backgroundGlow, Color.Transparent), center = center, radius = radius),
            )
        }
    }
}
