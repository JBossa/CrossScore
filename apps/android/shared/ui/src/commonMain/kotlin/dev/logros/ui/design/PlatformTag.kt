package dev.logros.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.logros.core.model.Platform
import dev.logros.ui.sync.platformLabel
import dev.logros.ui.theme.Logros

fun platformTagTestTag(platform: Platform): String = "platform-tag-${platform.name}"

/** Logotipo monocromático, con soporte neutro solo cuando se superpone al arte. */
@Composable
fun PlatformTag(platform: Platform, modifier: Modifier = Modifier, size: Dp = 22.dp, onArtwork: Boolean = false) {
    val p = Logros.palette
    val description = platformLabel(platform)
    val backdrop = if (onArtwork) Modifier.background(Color(0xED191F22), RoundedCornerShape(5.dp)) else Modifier
    Box(
        modifier
            .testTag(platformTagTestTag(platform))
            .size(size)
            .then(backdrop)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        PlatformLogo(platform, Modifier.size(size * if (onArtwork) 0.7f else 0.88f), tint = if (onArtwork) Color.White else p.text)
    }
}
