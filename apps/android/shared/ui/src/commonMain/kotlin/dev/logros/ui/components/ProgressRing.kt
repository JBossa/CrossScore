package dev.logros.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.logros.ui.design.foilLayers
import dev.logros.ui.design.rememberCompletionShine
import dev.logros.ui.theme.Logros

/**
 * Anillo de progreso; [percent] en 0..100 o null si no hay logros. Con [foil], el arco es de foil: lo completado y el
 * completado medio de todas las plataformas.
 */
@Composable
fun ProgressRing(
    percent: Double?,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    color: Color = Logros.palette.accentLine,
    label: String? = percent?.let { "${it.toInt()}%" } ?: "—",
    trackColor: Color = Logros.palette.track,
    cap: StrokeCap = StrokeCap.Butt,
    strokeWidth: Dp = size / 8,
    fontSize: TextUnit = (size.value / 4).sp,
    foil: Boolean = false,
) {
    val isDark = Logros.palette.isDark
    val shine = if (foil) rememberCompletionShine() else null
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val w = strokeWidth.toPx()
            val inset = w / 2
            val arc = Size(this.size.width - w, this.size.height - w)
            drawArc(trackColor, 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(w))
            if (percent != null && percent > 0) {
                val sweep = (percent.coerceIn(0.0, 100.0) * 3.6).toFloat()
                if (shine != null) {
                    foilLayers(isDark, this.size.width, shine.value).forEach {
                        drawArc(it, -90f, sweep, false, Offset(inset, inset), arc, style = Stroke(w, cap = cap))
                    }
                } else {
                    drawArc(color, -90f, sweep, false, Offset(inset, inset), arc, style = Stroke(w, cap = cap))
                }
            }
        }
        if (label != null) {
            Text(
                label,
                color = Logros.palette.text,
                fontSize = fontSize,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}
