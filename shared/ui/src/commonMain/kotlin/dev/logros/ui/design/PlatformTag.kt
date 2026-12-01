package dev.logros.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.logros.core.model.Platform
import dev.logros.ui.sync.platformLabel
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.frameOf
import dev.logros.ui.theme.onFrameOf

fun platformTagTestTag(platform: Platform): String = "platform-tag-${platform.name}"

/** Insignia cuadrada de la plataforma: logotipo vectorial sobre el color de su marca. */
@Composable
fun PlatformTag(platform: Platform, modifier: Modifier = Modifier, size: Dp = 22.dp) {
    val p = Logros.palette
    val description = platformLabel(platform)
    Box(
        modifier
            .testTag(platformTagTestTag(platform))
            .size(size)
            .background(p.frameOf(platform), RoundedCornerShape(6.dp))
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = platformLogoVector(platform),
            contentDescription = null,
            tint = p.onFrameOf(platform),
            modifier = Modifier.size(size * 0.68f),
        )
    }
}
