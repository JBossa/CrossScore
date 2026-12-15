package dev.logros.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.logros.core.model.Platform
import dev.logros.ui.components.ProgressBar
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.TileShape
import dev.logros.ui.theme.lineOf

/** Etiqueta de la zona del arte (2:3) de [CoverCard], para las pruebas. */
const val COVER_ART_TAG = "cover-art"
internal const val CoverArtAspect = 2f / 3f
private val CoverTitleHeight = 18.sp
private val CoverCaptionHeight = 16.sp
private val CoverFooterTop = 9.dp
private val CoverFooterBottom = 11.dp
private val CoverTitleGap = 7.dp
private val CoverCaptionGap = 6.dp
private val CoverProgressHeight = 4.dp
private val CompactTitleHeight = 16.sp
private val CompactCaptionHeight = 14.sp
private val CompactFooterInset = 8.dp
private val CompactFooterGap = 4.dp
private const val CompactTitleLines = 2

internal fun Density.compactCoverFooterHeight() = (CompactFooterInset + CompactFooterGap) * 2 +
    CoverProgressHeight + CompactTitleHeight.toDp() * CompactTitleLines + CompactCaptionHeight.toDp()

/**
 * Portada vertical de un juego (2:3), la del Inicio y la de Juegos: [imageUrl] (la portada de SteamGridDB) o, si no hay o
 * no carga, [fallbackCoverUrl] (la carátula de la plataforma) entera sobre ella misma recortada y velada. Las carátulas
 * de Steam ya son verticales (600×900) y apenas cambian; el caso apaisado es el icono de PS4 de PSN (~1,8:1), que
 * recortado a 2:3 se quedaría en un trozo del centro. Sin ninguna, un degradado del acento con el mando y el título.
 *
 * Debajo, [title] en una línea, la barra con [percent] (0 sin total) del color de [platform] (o de [captionPlatform]; sin
 * ninguna, el acento) y [caption]. [completed]: borde y barra de foil y el sello de completado en la portada. [badge], si hay, va arriba a
 * la derecha de la portada. El ancho lo da [modifier]; el alto sale de él (portada 2:3 más el pie).
 */
@Composable
fun CoverCard(
    title: String,
    imageUrl: String?,
    fallbackCoverUrl: String?,
    caption: String,
    percent: Double?,
    badge: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    captionPlatform: Platform? = null,
    platform: Platform? = null,
    completed: Boolean = false,
) {
    val p = Logros.palette
    val t = Logros.type
    val compact = captionPlatform != null
    Column(
        modifier
            .focusGlow(TileShape)
            .then(if (completed) Modifier.background(p.surface, TileShape).completionBorder(TileShape)
                .semantics { contentDescription = "Completado" } else Modifier.glass(TileShape))
            .clip(TileShape)
            // Sin el velo de Material (gris, fuera de la paleta): el foco ya lo marca focusGlow.
            .clickable(interactionSource = null, indication = null, onClick = onClick),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(CoverArtAspect)) {
            CoverArt(title, imageUrl, fallbackCoverUrl, Modifier.fillMaxSize().testTag(COVER_ART_TAG))
            if (badge != null) {
                Box(Modifier.align(Alignment.TopEnd).padding(7.dp)) { badge() }
            }
            if (completed) CompletionSeal(Modifier.align(Alignment.BottomStart).padding(7.dp), size = if (compact) 24.dp else 28.dp)
        }
        val side = if (compact) CompactFooterInset else 10.dp
        Column(
            Modifier.padding(
                start = side, end = side,
                top = if (compact) CompactFooterInset else CoverFooterTop,
                bottom = if (compact) CompactFooterInset else CoverFooterBottom,
            ),
        ) {
            val titleLines = if (compact) CompactTitleLines else 1
            Text(
                title,
                style = t.body.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = if (compact) 12.sp else 13.sp,
                    lineHeight = if (compact) CompactTitleHeight else CoverTitleHeight,
                ),
                color = p.text,
                minLines = titleLines,
                maxLines = titleLines,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(if (compact) CompactFooterGap else CoverTitleGap))
            ProgressBar(
                ((percent ?: 0.0) / 100.0).toFloat(),
                color = (platform ?: captionPlatform)?.let(p::lineOf) ?: p.accentLine,
                height = CoverProgressHeight,
                trackColor = p.track,
                completed = completed,
            )
            Spacer(Modifier.height(if (compact) CompactFooterGap else CoverCaptionGap))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                if (captionPlatform != null) PlatformTag(captionPlatform, size = 13.dp)
                Text(
                    caption,
                    style = t.label.copy(
                        fontWeight = FontWeight.Normal, fontSize = 11.sp,
                        lineHeight = if (compact) CompactCaptionHeight else CoverCaptionHeight,
                    ),
                    color = p.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun CoverArt(title: String, imageUrl: String?, fallbackCoverUrl: String?, modifier: Modifier) {
    val p = Logros.palette
    var imageFailed by remember(imageUrl) { mutableStateOf(false) }
    var coverFailed by remember(fallbackCoverUrl) { mutableStateOf(false) }
    Box(modifier.background(p.track)) {
        when {
            imageUrl != null && !imageFailed -> AsyncImage(
                model = imageUrl,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                onError = { imageFailed = true },
            )
            fallbackCoverUrl != null && !coverFailed -> {
                AsyncImage(
                    model = fallbackCoverUrl,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    onError = { coverFailed = true },
                )
                Box(Modifier.fillMaxSize().background(p.background.copy(alpha = 0.62f)))
                AsyncImage(
                    model = fallbackCoverUrl,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp),
                    contentScale = ContentScale.Fit,
                )
            }
            else -> ArtPlaceholder(title)
        }
    }
}

/** Sin arte: degradado suave del acento con el mando y el título. */
@Composable
private fun ArtPlaceholder(title: String) {
    val p = Logros.palette
    val top = p.accentSoft
    val bottom = p.track
    Column(
        Modifier
            .fillMaxSize()
            .drawBehind { drawRect(Brush.verticalGradient(listOf(top, bottom))) }
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(LogrosIcons.Games, contentDescription = null, tint = p.accentLine, modifier = Modifier.size(34.dp))
        Spacer(Modifier.height(10.dp))
        Text(
            title,
            style = Logros.type.title.copy(fontSize = 15.sp, lineHeight = 19.sp),
            color = p.text,
            textAlign = TextAlign.Center,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
