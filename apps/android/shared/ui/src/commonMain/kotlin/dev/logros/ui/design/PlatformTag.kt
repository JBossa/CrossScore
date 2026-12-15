package dev.logros.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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

/** Logotipo de plataforma. En la Vitrina va a color sobre una placa oscura. */
@Composable
fun PlatformTag(
    platform: Platform,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
    onArtwork: Boolean = false,
    enVitrina: Boolean = false,
) {
    val p = Logros.palette
    val colorDePlataforma = when (platform) {
        Platform.PSN -> Color(0xFF72ACFF)
        Platform.STEAM -> Color(0xFF7BCBEE)
        Platform.RETROACHIEVEMENTS -> Color(0xFFF5B95A)
        Platform.XBOX -> Color(0xFF78CF73)
    }
    val forma = RoundedCornerShape(if (enVitrina) 6.dp else 5.dp)
    val backdrop = when {
        enVitrina -> Modifier.background(Color(0xFF171B23), forma).border(1.dp, colorDePlataforma.copy(alpha = 0.55f), forma)
        onArtwork -> Modifier.background(Color(0xED191F22), forma)
        else -> Modifier
    }
    Box(
        modifier
            .testTag(platformTagTestTag(platform))
            .size(size)
            .then(backdrop)
            .then(if (enVitrina) Modifier else Modifier.semantics { contentDescription = platformLabel(platform) }),
        contentAlignment = Alignment.Center,
    ) {
        val tinta = when {
            enVitrina && platform == Platform.RETROACHIEVEMENTS -> null
            enVitrina -> colorDePlataforma
            onArtwork -> Color.White
            else -> p.text
        }
        PlatformLogo(platform, Modifier.size(size * if (enVitrina || onArtwork) 0.7f else 0.88f), tint = tinta)
    }
}
