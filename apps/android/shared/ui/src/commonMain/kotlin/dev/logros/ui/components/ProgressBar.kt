package dev.logros.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.logros.ui.theme.Logros

/** Barra de progreso; [fraction] en 0..1. Con [brush] (p. ej. el holográfico de completado), el relleno es ese degradado. */
@Composable
fun ProgressBar(
    fraction: Float,
    modifier: Modifier = Modifier,
    color: Color = Logros.palette.accentLine,
    height: Dp = 6.dp,
    trackColor: Color = Logros.palette.track,
    brush: Brush? = null,
) {
    val shape = RoundedCornerShape(height / 2)
    Box(modifier.fillMaxWidth().height(height).background(trackColor, shape)) {
        val fill = Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f))
        Box(if (brush != null) fill.background(brush, shape) else fill.background(color, shape))
    }
}
