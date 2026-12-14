package dev.logros.ui.games.parts

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.logros.ui.design.COVER_ART_TAG
import dev.logros.ui.design.LogrosIcons
import dev.logros.ui.design.PlatformTag
import dev.logros.ui.design.foilLayers
import dev.logros.ui.design.rememberCompletionShine
import dev.logros.ui.games.GameRowUi
import dev.logros.ui.sync.platformLabel
import dev.logros.ui.theme.Logros

/*
 * La Vitrina como una sala de museo: cada juego completado cuelga en un marco barroco de foil (volutas en las esquinas
 * y crestería arriba) con su placa debajo. Medidas en dp; el alto de la carta es 1,5 × el ancho + [SHOWCASE_EXTRA_HEIGHT].
 */

const val SHOWCASE_FRAME_TAG = "showcase-frame"

/** Lo que las volutas sobresalen del marco por los lados. */
private val Overhang = 8.dp
/** Lo que la crestería sobresale por arriba. */
private val CrestRoom = 14.dp
/** Ancho de la moldura y del filete oscuro que rodea la portada. */
private val Molding = 12.dp
private val Lip = 2.dp
private val PlaqueGap = 18.dp
private val PlaqueHeight = 54.dp

/**
 * Alto de la carta además de 1,5 × su ancho (el de una portada 2:3 de ese ancho): la portada pierde el voladizo, la
 * moldura y el filete a cada lado, y se suman la crestería, la moldura y el filete arriba y abajo, la separación y la placa.
 */
internal val SHOWCASE_EXTRA_HEIGHT = CrestRoom + (Molding + Lip) * 2 + PlaqueGap + PlaqueHeight -
    (Overhang + Molding + Lip) * 2 * 1.5f

private val PlaqueTop = Color(0xFF2C3140)
private val PlaqueBottom = Color(0xFF1C2029)
private val LipColor = Color(0xFF1F222B)

/** Una obra de la Vitrina: [row] enmarcada, con su placa (título, plataforma y logros, y cómo se completó). */
@Composable
internal fun ShowcaseCard(row: GameRowUi, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val palette = Logros.palette
    val covers = listOfNotNull(
        row.coverArtUrl?.let { ArtworkSource(it) },
        row.coverUrl?.let { ArtworkSource(it, fit = true) },
        row.igdbCoverUrl?.let { ArtworkSource(it) },
    ).distinctBy { it.url }
    val spotlight = if (palette.isDark) Color(0x1FFFF3D8) else Color.Transparent
    // El foco es de la carta entera (marco y placa); el halo lo dibuja el marco.
    var focused by remember { mutableStateOf(false) }
    val grow by animateFloatAsState(if (focused) 1.02f else 1f, tween(120))
    val glow = if (palette.isDark) Color.White else palette.text
    Column(
        modifier
            .drawBehind {
                // El foco del techo sobre la obra.
                drawRect(
                    Brush.radialGradient(
                        listOf(spotlight, Color.Transparent),
                        center = Offset(size.width / 2, 0f),
                        radius = size.width * 0.9f,
                    ),
                )
            }
            .semantics(mergeDescendants = true) {}
            .onFocusChanged { focused = it.isFocused }
            .clickable(role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(CrestRoom))
        Box(
            Modifier
                .padding(horizontal = Overhang)
                .fillMaxWidth()
                .testTag(SHOWCASE_FRAME_TAG)
                .graphicsLayer { scaleX = grow; scaleY = grow }
                .drawWithContent {
                    drawContent()
                    if (focused) {
                        val halo = 2.5.dp.toPx()
                        drawRect(glow.copy(alpha = 0.10f), Offset(-halo, -halo), Size(size.width + 2 * halo, size.height + 2 * halo), style = Stroke(halo * 2))
                        drawRect(glow.copy(alpha = 0.5f), Offset(-halo, -halo), Size(size.width + 2 * halo, size.height + 2 * halo), style = Stroke(1.5.dp.toPx()))
                    }
                }
                .shadow(10.dp, RectangleShape, clip = false)
                .baroqueFrame(),
        ) {
            Box(
                Modifier
                    .padding(Molding)
                    .background(LipColor)
                    .padding(Lip)
                    .fillMaxWidth()
                    .aspectRatio(2f / 3f),
            ) {
                GameArtwork(covers, Modifier.fillMaxSize().testTag(COVER_ART_TAG)) {
                    Box(Modifier.fillMaxSize().background(palette.surfaceRaised), contentAlignment = Alignment.Center) {
                        Icon(LogrosIcons.Games, null, Modifier.size(32.dp), tint = palette.textMuted)
                    }
                }
                PlatformTag(row.platform, Modifier.align(Alignment.TopStart).padding(6.dp), size = 18.dp, onArtwork = true)
            }
        }
        Spacer(Modifier.height(PlaqueGap))
        Plaque(row, Modifier.padding(horizontal = Overhang + 6.dp))
    }
}

/** La placa de museo, oscura en los dos temas, con el texto grabado en plata. */
@Composable
private fun Plaque(row: GameRowUi, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .height(PlaqueHeight)
            .shadow(4.dp, PlaqueShape)
            .background(Brush.verticalGradient(listOf(PlaqueTop, PlaqueBottom)), PlaqueShape)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterVertically),
    ) {
        PlaqueLine(row.title, Color(0xFFEEF0F5), 12.sp, FontWeight.SemiBold)
        PlaqueLine("${platformLabel(row.platform)} · ${row.progressText}", Color(0xFFA9B0C0), 10.sp)
        row.completionText?.let { PlaqueLine(it, Color(0xFF8E95A6), 9.5.sp) }
    }
}

private val PlaqueShape = RoundedCornerShape(3.dp)

@Composable
private fun PlaqueLine(text: String, color: Color, size: TextUnit, weight: FontWeight = FontWeight.Normal) {
    Text(
        text, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        style = Logros.type.label.copy(fontSize = size, lineHeight = size * 1.3f, fontWeight = weight),
    )
}

// Volutas de una esquina (la superior izquierda) y la crestería, en cajas de 40 × 40 y 40 × 20.
private val CornerScroll: Path = PathParser().parsePathString(
    "M4 4h14c4 0 6 3 4 6-2 2-5 1-5-1 0-2 2-2 2-1M4 4v14c0 4 3 6 6 4 2-2 1-5-1-5-2 0-2 2-1 2" +
        "M4 4c6 1 10 5 11 11 1 4 5 5 7 3M9 26c-3 4 0 9 5 8M26 9c4-3 9 0 8 5",
).toPath()
private val Crest: Path = PathParser().parsePathString(
    "M20 2c3 4 9 4 12 1 2 3-1 8-6 8 3 2 1 6-3 5-1 2-2 3-3 3s-2-1-3-3c-4 1-6-3-3-5-5 0-8-5-6-8 3 3 9 3 12-1z",
).toPath()
private val OrnamentShadow = Color(0x8C000000)
private val Bevel = Color(0x70FFFFFF)
private val BevelShade = Color(0x6E000000)

/**
 * La moldura: foil con su franja, biselada (luz arriba y a la izquierda, sombra abajo y a la derecha), y encima del
 * contenido las volutas de las esquinas y la crestería, en plata clara con la misma franja.
 */
@Composable
private fun Modifier.baroqueFrame(): Modifier {
    val isDark = Logros.palette.isDark
    val shine = rememberCompletionShine()
    return drawWithCache {
        val bevel = 2.dp.toPx()
        val corner = 34.dp.toPx()
        val cornerOut = 9.dp.toPx()
        val crestWidth = 44.dp.toPx()
        val crestOut = 15.dp.toPx()
        onDrawWithContent {
            val phase = shine.value
            foilLayers(isDark, size.width, phase).forEach { drawRect(it) }
            drawRect(Bevel, Offset.Zero, Size(size.width, bevel))
            drawRect(Bevel, Offset.Zero, Size(bevel, size.height))
            drawRect(BevelShade, Offset(0f, size.height - bevel), Size(size.width, bevel))
            drawRect(BevelShade, Offset(size.width - bevel, 0f), Size(bevel, size.height))
            drawContent()
            val ornaments = foilLayers(isDark = true, width = 40f, phase = phase, bright = true)
            // Cada esquina es la superior izquierda reflejada.
            listOf(
                Triple(-cornerOut, -cornerOut, Offset(1f, 1f)),
                Triple(size.width + cornerOut, -cornerOut, Offset(-1f, 1f)),
                Triple(-cornerOut, size.height + cornerOut, Offset(1f, -1f)),
                Triple(size.width + cornerOut, size.height + cornerOut, Offset(-1f, -1f)),
            ).forEach { (x, y, mirror) ->
                translate(x, y) {
                    scale(mirror.x * corner / 40f, mirror.y * corner / 40f, pivot = Offset.Zero) {
                        drawCornerScroll(ornaments)
                    }
                }
            }
            translate(size.width / 2 - crestWidth / 2, -crestOut) {
                scale(crestWidth / 40f, crestWidth / 40f, pivot = Offset.Zero) {
                    translate(0.6f, 0.8f) { drawPath(Crest, OrnamentShadow) }
                    ornaments.forEach { drawPath(Crest, it) }
                    drawCircle(LipColor, 2.4f, Offset(20f, 11f))
                }
            }
        }
    }
}

private fun DrawScope.drawCornerScroll(brushes: List<Brush>) {
    val line = Stroke(3.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    translate(0.6f, 0.8f) {
        drawPath(CornerScroll, OrnamentShadow, style = line)
        drawCircle(OrnamentShadow, 3.2f, Offset(12f, 12f))
    }
    brushes.forEach {
        drawPath(CornerScroll, it, style = line)
        drawCircle(it, 3.2f, Offset(12f, 12f))
    }
}
