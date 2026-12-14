package dev.logros.ui.profile.parts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.ui.design.CoverCard
import dev.logros.ui.design.widenBy
import dev.logros.ui.games.parts.CompletionBadge
import dev.logros.ui.profile.ShowcaseUi
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.lineOf
import dev.logros.ui.theme.paletteFor

private val CardMinWidth = 112.dp
private val CardMaxWidth = 154.dp
private val CardGap = 14.dp
private const val CardHeightFraction = 0.22f

/**
 * Expositor de completista de Steam: fila desplazable de portadas verticales ([CoverCard]) con insignia de trofeo.
 */
@Composable
fun ProfileShowcase(
    title: String,
    items: List<ShowcaseUi>,
    viewportHeight: Dp,
    edgeRoom: Dp,
    state: LazyListState,
    onOpen: (GameKey) -> Unit,
    itemModifier: (Int, ShowcaseUi) -> Modifier,
    modifier: Modifier = Modifier,
) {
    val p = Logros.palette
    val dark = remember(p.accent) { paletteFor(dark = true, accent = p.accent) }
    val steamLine = dark.lineOf(Platform.STEAM)
    val cardWidth = (viewportHeight * CardHeightFraction).coerceIn(CardMinWidth, CardMaxWidth)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            title,
            style = Logros.type.title,
            color = p.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        LazyRow(
            Modifier.fillMaxWidth().widenBy(edgeRoom),
            state = state,
            contentPadding = PaddingValues(horizontal = edgeRoom),
            horizontalArrangement = Arrangement.spacedBy(CardGap),
        ) {
            itemsIndexed(items, key = { _, s -> "${s.key.platform.name}:${s.key.externalId}" }) { i, s ->
                CoverCard(
                    title = s.title,
                    imageUrl = s.coverArtUrl,
                    fallbackCoverUrl = s.coverUrl,
                    caption = s.caption,
                    percent = s.percent,
                    platform = Platform.STEAM,
                    completed = (s.percent ?: 0.0) >= 100.0,
                    badge = {
                        Box(
                            Modifier
                                .size(26.dp)
                                .background(dark.background.copy(alpha = 0.88f), CircleShape)
                                .border(1.5.dp, steamLine, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            CompletionBadge(Platform.STEAM, "Completado al 100%", size = 16.dp)
                        }
                    },
                    onClick = { onOpen(s.key) },
                    modifier = Modifier.width(cardWidth).then(itemModifier(i, s)),
                )
            }
        }
    }
}
