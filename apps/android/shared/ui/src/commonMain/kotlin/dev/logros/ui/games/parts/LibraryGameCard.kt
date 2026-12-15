package dev.logros.ui.games.parts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.CardDefaults
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.logros.ui.design.COVER_ART_TAG
import dev.logros.ui.design.CompletionFrameEdge
import dev.logros.ui.design.CompletionSeal
import dev.logros.ui.design.LogrosIcons
import dev.logros.ui.design.PlatformTag
import dev.logros.ui.design.SelloSubset
import dev.logros.ui.design.TamañoSelloSubset
import dev.logros.ui.design.completionBorder
import dev.logros.ui.design.lensFlare
import dev.logros.ui.design.twinkleSparkles
import dev.logros.ui.design.completionTextColor
import dev.logros.ui.design.focusGlow
import dev.logros.ui.games.GameRowUi
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.TileShape

@Composable
internal fun LibraryGameCard(
    row: GameRowUi,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showcase: Boolean = false,
    badge: @Composable () -> Unit,
) {
    val palette = Logros.palette
    val covers = listOfNotNull(
        row.coverArtUrl?.let { ArtworkSource(it) },
        row.coverUrl?.let { ArtworkSource(it, fit = true) },
        row.igdbCoverUrl?.let { ArtworkSource(it) },
    ).distinctBy { it.url }
    OutlinedCard(
        onClick = onClick,
        modifier = modifier.focusGlow(TileShape)
            .then(if (row.completed) Modifier.semantics {
                contentDescription = if (showcase) row.descripcionVitrina() else "Completado"
            } else Modifier)
            // En la Vitrina, al azar y por encima del foil: chispas y el resplandor de una lente.
            .then(if (showcase && row.completed) Modifier.twinkleSparkles(CardFrame).lensFlare(CardFrame) else Modifier)
            .then(if (row.completed) Modifier.completionBorder(TileShape, CardFrame) else Modifier),
        shape = TileShape,
        colors = CardDefaults.outlinedCardColors(containerColor = palette.surface, contentColor = palette.text),
        border = BorderStroke(1.dp, if (row.completed) Color.Transparent else palette.border),
    ) {
        // Completado: el contenido va hacia dentro del marco de foil, como la ilustración de una carta.
        Column(
            if (row.completed) Modifier.padding(CardFrame).clip(FramedShape).border(1.dp, CompletionFrameEdge, FramedShape)
            else Modifier,
        ) {
            Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f)) {
                GameArtwork(covers, Modifier.fillMaxSize().testTag(COVER_ART_TAG)) {
                    Column(
                        Modifier.fillMaxSize().background(palette.surfaceRaised).padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
                    ) {
                        Icon(LogrosIcons.Games, null, Modifier.size(32.dp), tint = palette.textMuted)
                    }
                }
                if (showcase) {
                    InsigniasVitrina(row, Modifier.matchParentSize())
                } else {
                    PlatformTag(row.platform, Modifier.align(Alignment.TopStart).padding(7.dp), size = 20.dp, onArtwork = true)
                    Box(Modifier.align(Alignment.TopEnd).padding(7.dp)) { badge() }
                    if (row.completed) CompletionSeal(Modifier.align(Alignment.BottomStart).padding(7.dp))
                }
            }
            Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(row.title, style = Logros.type.body.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.text, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    // En la Vitrina la plataforma ya va en la placa de la portada.
                    if (showcase) Spacer(Modifier.weight(1f))
                    else Text(
                        row.platformCaption,
                        Modifier.weight(1f), style = Logros.type.label.copy(fontSize = 11.sp),
                        color = palette.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    if (showcase || row.progressSegments.size > 1) {
                        Text(row.progressText, style = Logros.type.label.copy(fontSize = 11.sp), color = palette.textMuted)
                    }
                }
                if (!showcase) {
                    GameProgressBar(row.progressSegments, row.platform)
                    Text(
                        completionFooter(row.completionText, row.playtimeText, completionTextColor(palette.isDark)),
                        modifier = Modifier.heightIn(min = 16.dp),
                        style = Logros.type.label.copy(fontSize = 11.sp),
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private val MargenInsignias = 7.dp
private val PlacaVitrina = 32.dp
private val SelloVitrina = 36.dp
private val SeparaciónSellos = 3.dp

@Composable
private fun InsigniasVitrina(fila: GameRowUi, modifier: Modifier) {
    BoxWithConstraints(modifier) {
        PlatformTag(fila.platform, Modifier.align(Alignment.TopEnd).padding(MargenInsignias), size = PlacaVitrina, enVitrina = true)
        if (fila.completed) {
            // En portadas estrechas se deja libre la altura de la placa. Se mide en píxeles como el Column.
            val espacios = with(LocalDensity.current) {
                val margen = MargenInsignias.roundToPx()
                val sello = SelloVitrina.roundToPx()
                val placa = PlacaVitrina.roundToPx()
                val separación = SeparaciónSellos.roundToPx()
                val paso = TamañoSelloSubset.roundToPx() + separación
                val selloConMargen = sello + 2 * margen
                val reserva = selloConMargen + if (constraints.maxWidth < selloConMargen + placa) placa + separación else 0
                if (constraints.maxWidth < selloConMargen) 0
                else ((constraints.maxHeight - reserva) / paso).coerceAtLeast(0)
            }
            val sellos = remember(fila, espacios) { fila.sellosDeVitrina(espacios) }
            Column(
                Modifier.align(Alignment.BottomStart).padding(MargenInsignias),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(SeparaciónSellos),
            ) {
                if (sellos.restantes > 0) SelloSubset("+${sellos.restantes}")
                // El primer subset queda junto al sello principal.
                sellos.visibles.asReversed().forEach { SelloSubset() }
                CompletionSeal(size = SelloVitrina)
            }
        }
    }
}

/** El marco de foil de una tarjeta completada: grueso, como el borde de una carta. */
private val CardFrame = 4.dp
private val FramedShape = RoundedCornerShape(8.dp)

private fun completionFooter(completion: String?, playtime: String?, color: Color): AnnotatedString = buildAnnotatedString {
    if (completion != null) withStyle(SpanStyle(color = color, fontWeight = FontWeight.SemiBold)) { append(completion) }
    if (completion != null && playtime != null) append(" · ")
    if (playtime != null) append(playtime)
}
