package dev.logros.ui.design

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal val TamañoSelloSubset = 22.dp

/** Las ocho facetas de la estrella prismática sobre un disco de 22 px. */
private val Facetas = listOf(
    faceta(0xFFD8F5FF, 11f, 2.5f, 9f, 8.6f),
    faceta(0xFF9EA8C5, 13f, 8.6f, 11f, 2.5f),
    faceta(0xFFF2F1FF, 19f, 11f, 13f, 8.6f),
    faceta(0xFF8D9BB8, 13f, 13.4f, 19f, 11f),
    faceta(0xFFABD0E4, 11f, 19.5f, 13f, 13.4f),
    faceta(0xFF65748F, 9f, 13.4f, 11f, 19.5f),
    faceta(0xFFF5F8FF, 3f, 11f, 9f, 13.4f),
    faceta(0xFFC3BBE6, 9f, 8.6f, 3f, 11f),
)

private fun faceta(color: Long, x1: Float, y1: Float, x2: Float, y2: Float) = Color(color) to Path().apply {
    moveTo(11f, 11f)
    lineTo(x1, y1)
    lineTo(x2, y2)
    close()
}

@Composable
internal fun SelloSubset(indicador: String? = null, tamaño: Dp = TamañoSelloSubset) {
    Box(
        Modifier.size(tamaño).clearAndSetSemantics {}.drawWithCache {
            val cromo = Brush.linearGradient(
                0f to Color(0xFFF9FCFF), 0.23f to Color(0xFFB7BDC9), 0.46f to Color(0xFF65738D),
                0.68f to Color(0xFFDDE7F6), 0.86f to Color(0xFFB4AFDA), 1f to Color(0xFF828DA3),
                end = Offset(size.width * 0.65f, size.height),
            )
            onDrawBehind {
                val radio = size.minDimension / 2
                drawCircle(Color(0xFF181C25), radio)
                drawCircle(cromo, radio * (10.5f / 11f))
                drawCircle(Color(0xFF15191F), radio * (9.1f / 11f))
                if (indicador == null) scale(size.width / 22f, size.height / 22f, Offset.Zero) {
                    Facetas.forEach { (color, trazado) -> drawPath(trazado, color) }
                }
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        if (indicador != null) {
            val letra = minOf(9.dp, 24.dp / indicador.length)
            Text(indicador, color = Color(0xFFF0F3FA), fontWeight = FontWeight.SemiBold,
                fontSize = with(LocalDensity.current) { letra.toSp() }, maxLines = 1, softWrap = false)
        }
    }
}
