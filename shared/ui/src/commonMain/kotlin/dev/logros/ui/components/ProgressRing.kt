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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.LogrosColors

/**
 * Anillo de progreso; [percent] en 0..100 o null si no hay logros. [trackColor] y [cap]: el carril y el remate del arco
 * (por defecto, los de las pantallas heredadas).
 */
@Composable
fun ProgressRing(
    percent: Double?,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    color: Color = Logros.palette.accentLine,
    label: String? = percent?.let { "${it.toInt()}%" } ?: "—",
    trackColor: Color = LogrosColors.Track,
    cap: StrokeCap = StrokeCap.Butt,
) {
    val stroke = size / 8
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val w = stroke.toPx()
            val inset = w / 2
            val arc = Size(this.size.width - w, this.size.height - w)
            drawArc(trackColor, 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(w))
            if (percent != null && percent > 0) {
                val sweep = (percent.coerceIn(0.0, 100.0) * 3.6).toFloat()
                drawArc(color, -90f, sweep, false, Offset(inset, inset), arc, style = Stroke(w, cap = cap))
            }
        }
        if (label != null) {
            Text(label, color = LogrosColors.Text, fontSize = (size.value / 4).sp, fontWeight = FontWeight.Bold)
        }
    }
}
