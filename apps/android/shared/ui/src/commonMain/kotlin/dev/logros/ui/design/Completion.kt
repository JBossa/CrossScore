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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.logros.ui.theme.Logros
import kotlinx.coroutines.delay
import kotlin.math.abs

/*
 * «Foil»: el acabado de lo completado al 100 %, como el de una carta holográfica. Una base plateada que cruza, cada pocos
 * segundos, una franja iridiscente (rosa, violeta, cian, verde y amarillo); en las tarjetas, además, saltan destellos en
 * las esquinas al pasar la franja. Manda el metal, así que no se confunde con ningún color de plataforma (azul PSN,
 * celeste Steam, naranja RA, verde Xbox) ni con el acento que elija el usuario.
 */

/** Tono plano del foil, para lo que no lleva degradado (un icono, el texto del porcentaje). */
fun completionColor(isDark: Boolean): Color = if (isDark) Color(0xFFC9CED8) else Color(0xFF5E6573)

/** El texto «Completado» de un pie de tarjeta. */
fun completionTextColor(isDark: Boolean): Color = if (isDark) Color(0xFFDDE1E8) else Color(0xFF4B5260)

private val SilverDark = listOf(Color(0xFF9AA1AE), Color(0xFFDFE3EA), Color(0xFFA7ADB9))
private val SilverLight = listOf(Color(0xFF79808E), Color(0xFFB9BEC8), Color(0xFF838A97))
private val SilverBright = listOf(Color(0xFF9AA1AE), Color(0xFFEEF0F4), Color(0xFFA7ADB9))
private val SilverStops = listOf(0f, 0.45f, 1f)

private val Sheen = listOf(
    0f to Color.Transparent, 0.14f to Color.Transparent,
    0.26f to Color(0xC0FF7AD2), 0.36f to Color(0xC8A98BFF), 0.46f to Color(0xC86FDCFF),
    0.56f to Color(0xC07DFFB5), 0.66f to Color(0xC0FFE57A), 0.74f to Color(0xB0FF9AC4),
    0.86f to Color.Transparent, 1f to Color.Transparent,
)

// La franja va en diagonal (25° bajo la horizontal) y mide 2,5 veces el ancho; se repite, así que moverla un periodo
// entero la deja igual y el ciclo vuelve a empezar sin salto.
private const val SHEEN_SPAN = 2.5f
private const val DIAGONAL_X = 0.906f
private const val DIAGONAL_Y = 0.423f

/**
 * Las capas del foil sobre un tramo de [width] px que empieza en [originX]: la plata y, encima, la franja iridiscente en
 * la posición [phase] (0..1). [bright]: la plata clara aunque el tema sea claro (el sello, que va sobre la portada).
 */
fun foilLayers(isDark: Boolean, width: Float, phase: Float, originX: Float = 0f, bright: Boolean = false): List<Brush> {
    val w = width.coerceAtLeast(1f)
    val silver = when {
        bright -> SilverBright
        isDark -> SilverDark
        else -> SilverLight
    }
    val base = Brush.linearGradient(
        *SilverStops.zip(silver).toTypedArray(),
        start = Offset(originX, 0f),
        end = Offset(originX + w * DIAGONAL_X, w * DIAGONAL_Y),
    )
    val span = w * SHEEN_SPAN
    val x = originX - span + phase * span
    val sheen = Brush.linearGradient(
        *Sheen.toTypedArray(),
        start = Offset(x, 0f),
        end = Offset(x + span * DIAGONAL_X, span * DIAGONAL_Y),
        tileMode = TileMode.Repeated,
    )
    return listOf(base, sheen)
}

private const val SHINE_PERIOD_MS = 3600L
private const val SHINE_SWEEP_MS = 1600L

/** Dónde va la franja en el instante [timeMs]: cruza en [SHINE_SWEEP_MS] y descansa el resto del periodo. */
internal fun shinePhase(timeMs: Long): Float {
    val t = timeMs % SHINE_PERIOD_MS
    return if (t >= SHINE_SWEEP_MS) 0f else FastOutSlowInEasing.transform(t.toFloat() / SHINE_SWEEP_MS)
}

/**
 * La posición de la franja, con el reloj de fotogramas: todos los elementos completados brillan a la vez. Se lee al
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

/** El borde de foil de la tarjeta de un juego completado, con su franja y sus destellos. Se pinta encima del contenido. */
@Composable
fun Modifier.completionBorder(shape: Shape, width: Dp = 2.dp): Modifier {
    val isDark = Logros.palette.isDark
    val shine = rememberCompletionShine()
    val glow = if (isDark) Color.White else Color(0xFF8F9BFF)
    return drawWithCache {
        val stroke = width.toPx()
        val outline = shape.createOutline(Size(size.width - stroke, size.height - stroke), layoutDirection, this)
        onDrawWithContent {
            drawContent()
            val phase = shine.value
            translate(stroke / 2, stroke / 2) {
                foilLayers(isDark, size.width, phase).forEach { drawOutline(outline, it, style = Stroke(stroke)) }
            }
            SparkleSpots.forEach { spot ->
                val strength = (1f - abs(phase - spot.phase) / SPARKLE_WINDOW).coerceIn(0f, 1f)
                if (strength > 0f) {
                    val center = Offset(spot.x * size.width + spot.dx.toPx(), spot.y * size.height)
                    drawSparkle(center, spot.radius.toPx() * strength, strength, phase * 90f, glow)
                }
            }
        }
    }
}

/** Un destello de las esquinas: su sitio (fracción del ancho y del alto, más un ajuste), su tamaño y cuándo salta. */
private class SparkleSpot(val x: Float, val y: Float, val dx: Dp, val radius: Dp, val phase: Float)

private val SparkleSpots = listOf(
    SparkleSpot(1f, 0f, (-16).dp, 6.dp, 0.3f),
    SparkleSpot(1f, 0.55f, 0.dp, 4.5.dp, 0.5f),
    SparkleSpot(0f, 0.8f, 0.dp, 5.dp, 0.7f),
)
private const val SPARKLE_WINDOW = 0.18f

/** Una estrella de cuatro puntas con su halo, de radio [radius], girada [degrees]. */
private fun DrawScope.drawSparkle(center: Offset, radius: Float, strength: Float, degrees: Float, glow: Color) {
    drawCircle(
        Brush.radialGradient(listOf(glow.copy(alpha = 0.75f * strength), Color.Transparent), center, radius * 1.8f),
        radius * 1.8f, center,
    )
    val star = Path().apply {
        val inner = radius * 0.22f
        moveTo(center.x, center.y - radius)
        lineTo(center.x + inner, center.y - inner)
        lineTo(center.x + radius, center.y)
        lineTo(center.x + inner, center.y + inner)
        lineTo(center.x, center.y + radius)
        lineTo(center.x - inner, center.y + inner)
        lineTo(center.x - radius, center.y)
        lineTo(center.x - inner, center.y - inner)
        close()
    }
    rotate(degrees, center) { drawPath(star, Color.White.copy(alpha = strength)) }
}

/** El relleno de foil de una barra completada. */
@Composable
fun Modifier.completionFill(shape: Shape): Modifier {
    val isDark = Logros.palette.isDark
    val shine = rememberCompletionShine()
    return drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        onDrawBehind { foilLayers(isDark, size.width, shine.value).forEach { drawOutline(outline, it) } }
    }
}

const val COMPLETION_SEAL_TAG = "completion-seal"
private val SealInk = Color(0xFF15191C)

/** Sello de «completado» sobre la portada: anillo de foil, con su franja, y una estrella blanca. */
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
                // Sobre la portada, siempre la plata clara: se lee igual en el tema claro y en el oscuro.
                foilLayers(isDark = true, width = this.size.width, phase = shine.value, bright = true).forEach { drawCircle(it) }
                drawCircle(SealInk, radius = this.size.minDimension * (11f / 28f))
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(LogrosIcons.Star, contentDescription = null, tint = Color.White, modifier = Modifier.size(size * (14f / 28f)))
    }
}
