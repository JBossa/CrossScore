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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.logros.ui.theme.Logros
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/*
 * «Foil»: el acabado de lo completado al 100 %, como el de una carta holográfica. Una base plateada que cruza, cada pocos
 * segundos, una franja iridiscente (rosa, violeta, cian, verde y amarillo); en las tarjetas, además, un holograma las
 * barre enteras y enciende destellos a su paso. Manda el metal, así que no se confunde con ningún color de plataforma (azul PSN,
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

private const val SHINE_PERIOD_MS = 2400L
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

/**
 * El marco de foil de la tarjeta de un juego completado, de [width] (grueso, como el borde de una carta: el contenido
 * va hacia dentro ese mismo margen), y encima de todo el holograma: el brillo que barre la tarjeta y sus destellos.
 */
@Composable
fun Modifier.completionBorder(shape: Shape, width: Dp = 2.dp): Modifier {
    val isDark = Logros.palette.isDark
    val shine = rememberCompletionShine()
    val glow = if (isDark) Color.White else Color(0xFF8F9BFF)
    return drawWithCache {
        val stroke = width.toPx()
        val ring = shape.createOutline(Size(size.width - stroke, size.height - stroke), layoutDirection, this)
        val card = shape.createOutline(size, layoutDirection, this)
        onDrawWithContent {
            drawContent()
            val phase = shine.value
            translate(stroke / 2, stroke / 2) {
                foilLayers(isDark, size.width, phase).forEach { drawOutline(ring, it, style = Stroke(stroke)) }
            }
            drawHologram(card, phase, glow)
        }
    }
}

/** El canto interior de un marco grueso: el contenido queda hundido, como la ilustración de una carta. */
val CompletionFrameEdge = Color(0x59000000)

/** La franja del holograma: casi transparente, con un reflejo blanco en el centro y los colores del foil a los lados. */
private val HoloBand = listOf(
    0f to Color.Transparent, 0.14f to Color(0x2EFF7AD2), 0.32f to Color(0x38A98BFF), 0.5f to Color(0x5CFFFFFF),
    0.68f to Color(0x386FDCFF), 0.86f to Color(0x2E7DFFB5), 1f to Color.Transparent,
)

/** Destellos repartidos por la tarjeta (fracciones del ancho y del alto) y su tamaño. */
private val HoloSparkles = listOf(
    Triple(0.18f, 0.12f, 6.dp), Triple(0.80f, 0.22f, 7.dp), Triple(0.50f, 0.40f, 5.dp), Triple(0.14f, 0.56f, 6.dp),
    Triple(0.86f, 0.62f, 5.dp), Triple(0.36f, 0.78f, 7.dp), Triple(0.72f, 0.90f, 5.dp),
)

/**
 * El holograma de una tarjeta, como al inclinar una carta de izquierda a derecha: una franja en diagonal la cruza
 * entera (portada incluida) y cada destello se enciende cuando la franja pasa por encima. En reposo no se ve.
 */
private fun DrawScope.drawHologram(card: Outline, phase: Float, glow: Color) {
    if (phase <= 0f || phase >= 1f) return
    val w = size.width
    val half = w * 0.35f
    val reach = DIAGONAL_X * w + DIAGONAL_Y * size.height
    val center = -half + phase * (reach + 2 * half)
    val direction = Offset(DIAGONAL_X, DIAGONAL_Y)
    drawOutline(card, Brush.linearGradient(*HoloBand.toTypedArray(), start = direction * (center - half), end = direction * (center + half)))
    HoloSparkles.forEach { (x, y, radius) ->
        val along = DIAGONAL_X * x * w + DIAGONAL_Y * y * size.height
        val strength = (1f - abs(along - center) / (w * 0.5f)).coerceIn(0f, 1f)
        if (strength > 0f) drawSparkle(Offset(x * w, y * size.height), radius.toPx() * strength, strength, phase * 120f, glow)
    }
}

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

/** Duración de un titileo de [twinkleSparkles] y espera entre dos, en milisegundos. */
internal const val TWINKLE_MS = 900L
internal const val TWINKLE_MIN_REST_MS = 700L
internal const val TWINKLE_MAX_REST_MS = 3200L

/**
 * Zona donde caen las chispas de [twinkleSparkles], en fracciones del ancho y del alto: dentro del marco y sobre la
 * portada, sin tapar el título ni la plataforma del pie.
 */
internal val TwinkleZoneX = 0.12f..0.88f
internal val TwinkleZoneY = 0.06f..0.72f

/** Una chispa: dónde está, su tamaño y su avance (0 apagada, 0..1 titilando). */
private class Twinkle {
    var x by mutableFloatStateOf(0f)
    var y by mutableFloatStateOf(0f)
    var radius by mutableFloatStateOf(6f)
    var peak by mutableFloatStateOf(1f)
    var progress by mutableFloatStateOf(0f)
}

/**
 * Chispas al azar sobre una carta de la Vitrina: cada una aparece en un sitio y un momento aleatorios, titila y gira un
 * poco, se apaga y salta a otro sitio. Cada carta lleva su propio azar, así que no titilan a la vez. A diferencia de los
 * destellos del holograma, no siguen la franja. Se dibujan encima de todo, así que va antes de [completionBorder].
 * Mientras una chispa espera no pide fotogramas.
 */
@Composable
fun Modifier.twinkleSparkles(frame: Dp = 4.dp, count: Int = 5): Modifier {
    val glow = if (Logros.palette.isDark) Color.White else Color(0xFF8F9BFF)
    val twinkles = remember(count) { List(count) { Twinkle() } }
    twinkles.forEach { twinkle ->
        LaunchedEffect(twinkle) {
            // Un desfase inicial distinto para cada chispa, para que no empiecen juntas.
            delay(Random.nextLong(0, TWINKLE_MAX_REST_MS))
            while (true) {
                twinkle.x = Random.nextFloat(TwinkleZoneX)
                twinkle.y = Random.nextFloat(TwinkleZoneY)
                twinkle.radius = 5f + Random.nextFloat() * 3f
                twinkle.peak = 0.8f + Random.nextFloat() * 0.4f
                val start = withInfiniteAnimationFrameMillis { it }
                do {
                    val now = withInfiniteAnimationFrameMillis { it }
                    twinkle.progress = ((now - start).toFloat() / TWINKLE_MS).coerceIn(0f, 1f)
                } while (twinkle.progress < 1f)
                twinkle.progress = 0f
                delay(Random.nextLong(TWINKLE_MIN_REST_MS, TWINKLE_MAX_REST_MS))
            }
        }
    }
    return drawWithContent {
        drawContent()
        // Las chispas no pisan el marco de foil ([frame]).
        val inset = frame.toPx()
        clipRect(inset, inset, size.width - inset, size.height - inset) {
            twinkles.forEach { twinkle ->
                val p = twinkle.progress
                if (p <= 0f || p >= 1f) return@forEach
                val strength = twinkleStrength(p)
                val radius = twinkle.radius.dp.toPx() * twinkle.peak * strength
                drawSparkle(Offset(twinkle.x * size.width, twinkle.y * size.height), radius, strength, p * 90f, glow)
            }
        }
    }
}

/** Brillo de una chispa con avance [progress]: crece hasta un poco antes de la mitad y se apaga. */
internal fun twinkleStrength(progress: Float): Float = sin(PI * progress.coerceIn(0f, 1f)).toFloat()

private fun Random.nextFloat(range: ClosedFloatingPointRange<Float>): Float =
    range.start + nextFloat() * (range.endInclusive - range.start)

/** Duración de un resplandor de [lensFlare] (al azar en este rango) y espera entre dos, en milisegundos. */
internal val FlareDurationsMs = 1800L..2600L
internal const val FLARE_MIN_REST_MS = 6000L
internal const val FLARE_MAX_REST_MS = 16000L

/** Zona del núcleo del resplandor, en fracciones del ancho y del alto: sobre la portada, lejos de los bordes. */
internal val FlareZoneX = 0.25f..0.75f
internal val FlareZoneY = 0.15f..0.55f

/**
 * Inclinación de la diagonal (la raya larga y los fantasmas), en grados. Cada resplandor elige una al azar en este rango
 * y, la mitad de las veces, la refleja (de arriba a la derecha hacia abajo a la izquierda).
 */
internal val FlareDiagonals = 25f..55f

/** Tamaño de cada resplandor respecto al de referencia, al azar en este rango. */
internal val FlareSizes = 0.8f..1.15f

/** Los aros fantasma: distancia al núcleo por la diagonal (negativa, hacia arriba a la izquierda) y diámetro. */
internal val FlareGhosts = listOf(-0.62f to 0.56f, -0.34f to 0.34f, 0.3f to 0.13f, 0.47f to 0.22f)

/** Los arcos del ojo de pez: diámetro, grosor (dp) y color de cada anillo, del más cálido al más frío. */
private val FlareArcs = listOf(
    Triple(0.62f, 3f, Color(0x40FFC27A)), Triple(0.72f, 2f, Color(0x30FF9AB8)),
    Triple(0.82f, 2.5f, Color(0x2486C8FF)), Triple(0.94f, 4f, Color(0x1CFFD9A0)),
)

/** Lo que se deslizan los fantasmas por la diagonal durante un resplandor, en fracciones del ancho. */
private const val FLARE_SLIDE = 0.06f

private val FlareHalo = listOf(
    0f to Color.White, 0.12f to Color(0xF2FFF4E0), 0.35f to Color(0xB0FFC27A), 0.7f to Color(0x40FF9A50),
    1f to Color(0x00FF9A50),
)
private val FlareGhostFill = listOf(0f to Color(0x14FFE0B8), 0.75f to Color(0x22FFE0B8), 1f to Color(0x38FFE9D0))
private val FlareGhostRing = Color(0x50FFE9D0)

/** El resplandor: dónde está el núcleo, su inclinación, su tamaño y su avance (0 apagado, 0..1 encendido). */
private class Flare {
    var x by mutableFloatStateOf(0.5f)
    var y by mutableFloatStateOf(0.3f)
    var diagonal by mutableFloatStateOf(FlareDiagonals.start)
    var size by mutableFloatStateOf(1f)
    var progress by mutableFloatStateOf(0f)
}

/**
 * El resplandor de una lente sobre una carta de la Vitrina, como el sol reflejado en una carta brillante: un núcleo
 * blanco y cálido con rayos en estrella; alrededor, los arcos concéntricos de una lente ojo de pez; y, en la diagonal de
 * su raya larga, los aros fantasma (grandes a un lado, pequeños al otro). Cada carta va a su ritmo: de vez en cuando se
 * enciende con sitio, inclinación, tamaño y duración al azar, los fantasmas se deslizan un poco por la diagonal y se
 * apaga despacio. Las medidas son fracciones del ancho de la carta, como en Windows. Se recorta dentro del marco de foil
 * ([frame]) y convive con [twinkleSparkles]. Va antes de [completionBorder].
 */
@Composable
fun Modifier.lensFlare(frame: Dp = 4.dp): Modifier {
    val flare = remember { Flare() }
    LaunchedEffect(flare) {
        delay(Random.nextLong(800, FLARE_MAX_REST_MS))
        while (true) {
            flare.x = Random.nextFloat(FlareZoneX)
            flare.y = Random.nextFloat(FlareZoneY)
            flare.diagonal = randomFlareDiagonal(Random)
            flare.size = Random.nextFloat(FlareSizes)
            val duration = Random.nextLong(FlareDurationsMs.first, FlareDurationsMs.last + 1)
            val start = withInfiniteAnimationFrameMillis { it }
            do {
                val now = withInfiniteAnimationFrameMillis { it }
                flare.progress = ((now - start).toFloat() / duration).coerceIn(0f, 1f)
            } while (flare.progress < 1f)
            flare.progress = 0f
            delay(Random.nextLong(FLARE_MIN_REST_MS, FLARE_MAX_REST_MS))
        }
    }
    return drawWithContent {
        drawContent()
        val p = flare.progress
        if (p <= 0f || p >= 1f) return@drawWithContent
        val inset = frame.toPx()
        clipRect(inset, inset, size.width - inset, size.height - inset) {
            drawLensFlare(Offset(flare.x * size.width, flare.y * size.height), p, flare.diagonal, flare.size)
        }
    }
}

/** Opacidad del resplandor con avance [progress]: se enciende rápido, se sostiene y se apaga despacio. */
internal fun flareOpacity(progress: Float): Float = when {
    progress <= 0f || progress >= 1f -> 0f
    progress < 0.25f -> progress / 0.25f
    progress < 0.65f -> 1f - (progress - 0.25f) / 0.4f * 0.1f
    else -> 0.9f * (1f - (progress - 0.65f) / 0.35f)
}

/** Escala del núcleo con avance [progress]: crece de 0,6 a 1 y se recoge a 0,9. */
internal fun flareScale(progress: Float): Float =
    if (progress < 0.3f) 0.6f + progress / 0.3f * 0.4f else 1f - (progress - 0.3f) / 0.7f * 0.1f

/** Una diagonal al azar, en grados: entre las dos inclinaciones de [FlareDiagonals] y, la mitad de las veces, reflejada. */
internal fun randomFlareDiagonal(random: Random): Float {
    val degrees = random.nextFloat(FlareDiagonals)
    return if (random.nextBoolean()) degrees else 180f - degrees
}

/** Dirección de una diagonal de [degrees] grados (vector unitario, con la y hacia abajo). */
internal fun flareDirection(degrees: Float): Offset = (degrees * PI.toFloat() / 180f).let { Offset(cos(it), sin(it)) }

/** Dibuja el resplandor con núcleo en [core], inclinado [diagonal] grados y a escala [scale] del de referencia. */
private fun DrawScope.drawLensFlare(core: Offset, progress: Float, diagonal: Float, scale: Float) {
    val alpha = flareOpacity(progress)
    val w = size.width * scale
    val direction = flareDirection(diagonal)
    // Los fantasmas se deslizan por la diagonal, como cuando la luz se mueve en la lente.
    val slide = direction * ((progress * 2f - 1f) * FLARE_SLIDE * w)
    FlareGhosts.forEach { (distance, diameter) ->
        val at = core + direction * (distance * w) + slide
        val radius = w * diameter / 2
        drawCircle(Brush.radialGradient(*FlareGhostFill.toTypedArray(), center = at, radius = radius), radius, at, alpha)
        drawCircle(FlareGhostRing, radius, at, alpha, Stroke(1.2.dp.toPx()))
    }
    scale(flareScale(progress), core) {
        FlareArcs.forEach { (diameter, thickness, color) ->
            drawFisheyeArc(core, w * diameter / 2, thickness.dp.toPx(), color, alpha)
        }
        val halo = w * 0.25f
        drawCircle(Brush.radialGradient(*FlareHalo.toTypedArray(), center = core, radius = halo), halo, core, alpha)
        drawRay(core, w * 1.5f, 3.dp.toPx(), diagonal, Color(0xC0FFE6C4), alpha)
        drawRay(core, w * 0.95f, 1.5.dp.toPx(), 0f, Color.White, alpha)
        drawRay(core, w * 0.6f, 1.5.dp.toPx(), 90f, Color.White, alpha)
        drawRay(core, w * 0.36f, 1.dp.toPx(), diagonal - 90f, Color(0xC0FFF4E0), alpha)
        drawRay(core, w * 0.3f, 1.dp.toPx(), -diagonal, Color(0x90FFF4E0), alpha)
        drawCircle(Color.White, w * 0.03f, core, alpha)
    }
}

/**
 * Un anillo del ojo de pez: se ve solo a los lados del núcleo, como dos paréntesis, porque el trazo se desvanece
 * arriba y abajo.
 */
private fun DrawScope.drawFisheyeArc(center: Offset, radius: Float, thickness: Float, color: Color, alpha: Float) {
    val clear = color.copy(alpha = 0f)
    val brush = Brush.horizontalGradient(
        0f to color, 0.32f to clear, 0.68f to clear, 1f to color,
        startX = center.x - radius, endX = center.x + radius,
    )
    drawCircle(brush, radius, center, alpha, Stroke(thickness))
}

/** Un rayo fino de [length] que se desvanece hacia las puntas, girado [degrees] alrededor de [center]. */
private fun DrawScope.drawRay(center: Offset, length: Float, thickness: Float, degrees: Float, color: Color, alpha: Float) {
    rotate(degrees, center) {
        val startX = center.x - length / 2
        drawRect(
            Brush.horizontalGradient(listOf(color.copy(alpha = 0f), color, color.copy(alpha = 0f)), startX, startX + length),
            Offset(startX, center.y - thickness / 2),
            Size(length, thickness),
            alpha,
        )
    }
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
