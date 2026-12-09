package dev.logros.ui.games.parts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.logros.ui.design.COVER_ART_TAG
import dev.logros.ui.design.LogrosIcons
import dev.logros.ui.design.PlatformTag
import dev.logros.ui.design.focusGlow
import dev.logros.ui.design.glass
import dev.logros.ui.games.GameRowUi
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.TileShape

@Composable
internal fun LibraryGameCard(
    row: GameRowUi,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: @Composable () -> Unit,
) {
    val palette = Logros.palette
    val covers = listOfNotNull(
        row.coverArtUrl?.let { ArtworkSource(it) },
        row.coverUrl?.let { ArtworkSource(it, fit = true) },
        row.igdbCoverUrl?.let { ArtworkSource(it) },
    ).distinctBy { it.url }
    Column(
        modifier.focusGlow(TileShape).glass(TileShape).clip(TileShape)
            .clickable(interactionSource = null, indication = null, onClick = onClick),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f)) {
            GameArtwork(covers, Modifier.fillMaxSize().testTag(COVER_ART_TAG)) {
                Column(
                    Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(palette.accentSoft, palette.track)))
                        .padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
                ) {
                    Icon(LogrosIcons.Games, null, Modifier.size(34.dp), tint = palette.accentLine)
                    Text(row.title, style = Logros.type.title, color = palette.text, textAlign = TextAlign.Center,
                        maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
            }
            PlatformTag(row.platform, Modifier.align(Alignment.TopStart).padding(7.dp), size = 20.dp)
            Box(Modifier.align(Alignment.TopEnd).padding(7.dp)) { badge() }
        }
        Column(Modifier.padding(start = 10.dp, end = 10.dp, top = 9.dp, bottom = 11.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(row.title, style = Logros.type.body.copy(fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp),
                color = palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            GameProgressBar(row.progressSegments, row.platform)
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                val caption = listOfNotNull(row.platformCaption, row.subPlatform).joinToString(" · ")
                Text(caption, Modifier.weight(1f), style = Logros.type.label.copy(fontSize = 11.sp),
                    color = palette.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (row.progressSegments.size > 1) {
                    Text(row.progressText, style = Logros.type.label.copy(fontSize = 11.sp), color = palette.textMuted)
                }
            }
            val etiquetas = listOfNotNull(row.completionText, row.playtimeText)
            if (etiquetas.isNotEmpty()) {
                Text(
                    etiquetas.joinToString(" · "), style = Logros.type.label.copy(fontSize = 11.sp),
                    color = palette.textMuted, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
