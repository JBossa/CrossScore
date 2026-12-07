package dev.logros.ui.games.parts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage

internal data class ArtworkSource(val url: String, val fit: Boolean = false)

@Composable
internal fun GameArtwork(
    sources: List<ArtworkSource>,
    modifier: Modifier = Modifier,
    description: String? = null,
    shade: Color = Color.Black.copy(alpha = 0.55f),
    placeholder: @Composable () -> Unit = {},
) {
    var index by remember(sources) { mutableIntStateOf(0) }
    val current = sources.getOrNull(index)
    Box(modifier) {
        if (current == null) {
            placeholder()
        } else {
            AsyncImage(
                model = current.url,
                contentDescription = if (current.fit) null else description,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                onError = { if (sources.getOrNull(index) == current) index++ },
            )
            if (current.fit) {
                Box(Modifier.fillMaxSize().background(shade))
                AsyncImage(
                    model = current.url,
                    contentDescription = description,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 5.dp),
                    contentScale = ContentScale.Fit,
                )
            }
        }
    }
}
