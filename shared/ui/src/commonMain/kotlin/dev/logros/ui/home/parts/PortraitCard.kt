package dev.logros.ui.home.parts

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.logros.ui.components.ProgressBar
import dev.logros.ui.design.LogrosIcons
import dev.logros.ui.design.focusGlow
import dev.logros.ui.design.glass
import dev.logros.ui.home.RecentTileUi
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.TileShape

/** Etiqueta de la zona del arte (2:3) de [PortraitCard], para las pruebas. */
const val PORTRAIT_ART_TAG = "portrait-art"

/**
 * Portada vertical de un juego reciente (2:3): la portada de SteamGridDB o, si no hay, la carátula de la plataforma
 * entera sobre ella misma recortada y velada. Las carátulas de Steam ya son verticales (600×900) y apenas cambian; el caso
 * apaisado es el icono de PS4 de PSN (~1,8:1), que recortado a 2:3 se quedaría en un trozo del centro. Debajo, el título
 * en una línea, la barra del acento y «<plataforma> · <p>%». El ancho lo da [modifier].
 */
@Composable
fun PortraitCard(tile: RecentTileUi, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val p = Logros.palette
    val t = Logros.type
    Column(
        modifier
            .focusGlow(TileShape)
            .glass(TileShape)
            .clip(TileShape)
            // Sin el velo de Material (gris, fuera de la paleta): el foco ya lo marca focusGlow.
            .clickable(interactionSource = null, indication = null, onClick = onClick),
    ) {
        PortraitArt(tile, Modifier.fillMaxWidth().aspectRatio(2f / 3f).testTag(PORTRAIT_ART_TAG))
        Column(Modifier.padding(start = 10.dp, end = 10.dp, top = 9.dp, bottom = 11.dp)) {
            Text(
                tile.title,
                style = t.body.copy(fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp),
                color = p.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(7.dp))
            ProgressBar(
                ((tile.percent ?: 0.0) / 100.0).toFloat(),
                color = p.accentLine,
                height = 4.dp,
                trackColor = p.track,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                tile.caption,
                style = t.label.copy(fontWeight = FontWeight.Normal, fontSize = 11.sp),
                color = p.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PortraitArt(tile: RecentTileUi, modifier: Modifier) {
    val p = Logros.palette
    val portrait = tile.portraitUrl
    val cover = tile.coverUrl
    var portraitFailed by remember(portrait) { mutableStateOf(false) }
    var coverFailed by remember(cover) { mutableStateOf(false) }
    Box(modifier.background(p.track)) {
        when {
            portrait != null && !portraitFailed -> AsyncImage(
                model = portrait,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                onError = { portraitFailed = true },
            )
            cover != null && !coverFailed -> {
                AsyncImage(
                    model = cover,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    onError = { coverFailed = true },
                )
                Box(Modifier.fillMaxSize().background(p.background.copy(alpha = 0.62f)))
                AsyncImage(
                    model = cover,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp),
                    contentScale = ContentScale.Fit,
                )
            }
            else -> ArtPlaceholder(tile.title)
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
