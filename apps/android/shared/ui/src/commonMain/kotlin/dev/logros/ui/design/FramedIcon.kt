package dev.logros.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.logros.core.model.Platform
import dev.logros.ui.sync.platformLabel
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.TileShape
import dev.logros.ui.theme.frameOf
import dev.logros.ui.theme.onFrameOf

/**
 * Icono cuadrado con marco del color de la plataforma y pestaña con su abreviatura.
 * No es enfocable: quien lo usa añade foco o clic.
 */
@Composable
fun FramedIcon(
    platform: Platform,
    imageUrl: String?,
    title: String,
    modifier: Modifier = Modifier,
    size: Dp = 96.dp,
    progress: Float? = null,
) {
    val p = Logros.palette
    val frame = p.frameOf(platform)
    val accent = SolidColor(p.accentLine)
    val innerShape = RoundedCornerShape(10.dp)
    Box(
        modifier
            .size(size)
            .clip(TileShape)
            .background(frame, TileShape)
            .semantics { contentDescription = title },
    ) {
        Box(Modifier.padding(4.dp).fillMaxWidth().height(size - 8.dp).clip(innerShape)) {
            if (imageUrl != null) {
                AsyncImage(
                    model = imageUrl,
                    contentDescription = null,
                    modifier = Modifier.matchParentSize().background(p.track),
                    contentScale = ContentScale.Crop,
                )
            } else {
                Box(Modifier.matchParentSize().background(p.accentSoft), contentAlignment = Alignment.Center) {
                    val initial = title.trim().take(1).uppercase()
                    if (initial.isNotEmpty()) {
                        Text(initial, style = Logros.type.title, color = p.text)
                    }
                }
            }
            if (progress != null) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(p.track)) {
                    Box(
                        Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(4.dp).background(accent),
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .background(frame, RoundedCornerShape(bottomEnd = 8.dp))
                .padding(horizontal = 5.dp, vertical = 3.dp)
                .semantics { contentDescription = platformLabel(platform) },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = platformLogoVector(platform),
                contentDescription = null,
                tint = p.onFrameOf(platform),
                modifier = Modifier.size(13.dp),
            )
        }
    }
}
