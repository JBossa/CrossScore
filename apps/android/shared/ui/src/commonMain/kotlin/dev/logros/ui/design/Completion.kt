package dev.logros.ui.design

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.logros.ui.theme.Logros
import kotlinx.coroutines.delay

/*
 * «Platino»: el acabado de lo completado al 100 %. Cromo plateado con un destello de luz que lo recorre cada pocos
 * segundos. No es un tono, así que no se confunde con ningún color de plataforma (azul PSN, celeste Steam, naranja RA,
 * verde Xbox) ni con el acento que elija el usuario.
 */

/** Tono plano del platino, para lo que no lleva degradado (un icono, el texto del porcentaje). */
fun completionColor(isDark: Boolean): Color = if (isDark) Color(0xFFC9CED8) else Color(0xFF5E6573)

/** El texto «Completado» de un pie de tarjeta. */
fun completionTextColor(isDark: Boolean): Color = if (isDark) Color(0xFFDDE1E8) else Color(0xFF4B5260)

private val ChromeDark = listOf(
    0f to Color(0xFF8C93A1), 0.30f to Color(0xFFC9CED8), 0.42f to Color(0xFFFFFFFF),
    0.54f to Color(0xFFC9CED8), 0.80f to Color(0xFF8C93A1), 1f to Color(0xFF8C93A1),
)
private val ChromeLight = listOf(
    0f to Color(0xFF6B7280), 0.30f to Color(0xFFA3AAB6), 0.42f to Color(0xFFEEF1F5),
    0.54f to Color(0xFFA3AAB6), 0.80f to Color(0xFF6B7280), 1f to Color(0xFF6B7280),
)

/**
 * El cromo sobre un tramo de [width] px que empieza en [originX]. Se repite cada [width], así que el destello, en la
 * posición [phase] (0..1), sale por un lado y entra por el otro sin salto.
 */
fun chromeBrush(isDark: Boolean, width: Float, phase: Float, originX: Float = 0f): Brush {
    val w = width.coerceAtLeast(1f)
    val x = originX + phase * w
    return Brush.linearGradient(
        *(if (isDark) ChromeDark else ChromeLight).toTypedArray(),
        start = Offset(x, 0f),
        end = Offset(x + w, w * 0.25f),
        tileMode = TileMode.Repeated,
    )
}

private const val SHINE_PERIOD_MS = 3600L
private const val SHINE_SWEEP_MS = 1400L

/** Dónde va el destello en el instante [timeMs]: cruza en [SHINE_SWEEP_MS] y descansa el resto del periodo. */
internal fun shinePhase(timeMs: Long): Float {
    val t = timeMs % SHINE_PERIOD_MS
    return if (t >= SHINE_SWEEP_MS) 0f else FastOutSlowInEasing.transform(t.toFloat() / SHINE_SWEEP_MS)
}

/**
 * La posición del destello, con el reloj de fotogramas: todos los elementos completados brillan a la vez. Se lee al
 * dibujar, así que solo repinta; mientras descansa no pide fotogramas.
 */
@Composable
fun rememberCompletionShine(): State<Float> {
    val phase = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        while (true) {
            val now = withInfiniteAnimationFrameMillis { t: Long -> phase.floatValue = shinePhase(t); t }
            val t = now % SHINE_PERIOD_MS
            if (t >= SHINE_SWEEP_MS) delay(SHINE_PERIOD_MS - t)
        }
    }
    return phase
}

/** El borde de platino de la tarjeta de un juego completado, con su destello. Se pinta encima del contenido. */
@Composable
fun Modifier.completionBorder(shape: Shape, width: Dp = 1.5.dp): Modifier {
    val isDark = Logros.palette.isDark
    val shine = rememberCompletionShine()
    return drawWithCache {
        val stroke = width.toPx()
        val outline = shape.createOutline(Size(size.width - stroke, size.height - stroke), layoutDirection, this)
        onDrawWithContent {
            drawContent()
            translate(stroke / 2, stroke / 2) {
                drawOutline(outline, chromeBrush(isDark, size.width, shine.value), style = Stroke(stroke))
            }
        }
    }
}

/** El relleno de platino de una barra completada. */
@Composable
fun Modifier.completionFill(shape: Shape): Modifier {
    val isDark = Logros.palette.isDark
    val shine = rememberCompletionShine()
    return drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        onDrawBehind { drawOutline(outline, chromeBrush(isDark, size.width, shine.value)) }
    }
}

const val COMPLETION_SEAL_TAG = "completion-seal"
private val SealInk = Color(0xFF15191C)

/** Sello de «completado» sobre la portada: anillo de platino, con su destello, y una estrella blanca. */
@Composable
fun CompletionSeal(modifier: Modifier = Modifier, size: Dp = 28.dp) {
    val shine = rememberCompletionShine()
    Box(
        modifier
            .testTag(COMPLETION_SEAL_TAG)
            .semantics { contentDescription = "Completado" }
            .size(size)
            .shadow(4.dp, CircleShape)
            .drawBehind {
                // Sobre la portada, siempre el cromo claro: se lee igual en el tema claro y en el oscuro.
                drawCircle(chromeBrush(isDark = true, width = this.size.width, phase = shine.value))
                drawCircle(SealInk, radius = this.size.minDimension * (11f / 28f))
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(LogrosIcons.Star, contentDescription = null, tint = Color.White, modifier = Modifier.size(size * (14f / 28f)))
    }
}
