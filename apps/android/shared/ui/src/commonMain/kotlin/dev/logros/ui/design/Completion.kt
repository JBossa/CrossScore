package dev.logros.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * El estilo de «completado al 100 %», igual en todas las plataformas: un degradado tornasolado que no se confunde con
 * ningún color de plataforma (azul PSN, celeste Steam, naranja RA, verde Xbox).
 */
val HoloStops: Array<Pair<Float, Color>> = arrayOf(
    0f to Color(0xFFFF7AD9),
    0.25f to Color(0xFFB18CFF),
    0.50f to Color(0xFF6FE3FF),
    0.72f to Color(0xFF8AFFC1),
    1f to Color(0xFFFFE27A),
)

/** Un tono medio del degradado, para lo que no admite degradado (la pista de una barra, un icono pequeño). */
val HoloMid = Color(0xFFB18CFF)

/** Degradado holográfico a lo ancho de lo que pinta (de la esquina superior izquierda a la inferior derecha). */
val HoloBrush: Brush = Brush.linearGradient(*HoloStops)

/** Degradado holográfico entre dos puntos: para un trozo de una barra, que no ocupa todo el lienzo. */
fun holoBrush(start: Offset, end: Offset): Brush = Brush.linearGradient(*HoloStops, start = start, end = end)

const val COMPLETION_SEAL_TAG = "completion-seal"
private val SealInk = Color(0xFF15191C)

/** El borde holográfico de la tarjeta de un juego completado, en lugar del de 1 dp. */
fun Modifier.holoBorder(shape: Shape, width: Dp = 1.5.dp): Modifier = border(width, HoloBrush, shape)

/** Sello de «completado» sobre la portada: anillo holográfico con una estrella blanca. */
@Composable
fun CompletionSeal(modifier: Modifier = Modifier, size: Dp = 28.dp) {
    Box(
        modifier
            .testTag(COMPLETION_SEAL_TAG)
            .semantics { contentDescription = "Completado" }
            .size(size)
            .shadow(4.dp, CircleShape)
            .background(HoloBrush, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(size * (22f / 28f)).background(SealInk, CircleShape), contentAlignment = Alignment.Center) {
            Icon(LogrosIcons.Star, contentDescription = null, tint = Color.White, modifier = Modifier.size(size * (14f / 28f)))
        }
    }
}
