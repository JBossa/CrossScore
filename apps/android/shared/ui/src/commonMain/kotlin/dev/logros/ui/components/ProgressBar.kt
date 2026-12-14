package dev.logros.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.logros.ui.design.completionFill
import dev.logros.ui.theme.Logros

/** Barra de progreso; [fraction] en 0..1. Si [completed], el relleno es de foil, con su franja iridiscente. */
@Composable
fun ProgressBar(
    fraction: Float,
    modifier: Modifier = Modifier,
    color: Color = Logros.palette.accentLine,
    height: Dp = 6.dp,
    trackColor: Color = Logros.palette.track,
    completed: Boolean = false,
) {
    val shape = RoundedCornerShape(height / 2)
    Box(modifier.fillMaxWidth().height(height).background(trackColor, shape)) {
        val fill = Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f))
        Box(if (completed) fill.completionFill(shape) else fill.background(color, shape))
    }
}
