package dev.logros.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.logros.core.model.Platform
import dev.logros.ui.games.platformBadge
import dev.logros.ui.sync.platformLabel
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.frameOf
import dev.logros.ui.theme.onFrameOf

/** Insignia cuadrada de la plataforma: abreviatura sobre el color de su marco. */
@Composable
fun PlatformTag(platform: Platform, modifier: Modifier = Modifier, size: Dp = 22.dp) {
    val p = Logros.palette
    val description = platformLabel(platform)
    Box(
        modifier
            .size(size)
            .background(p.frameOf(platform), RoundedCornerShape(6.dp))
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Text(platformBadge(platform), style = Logros.type.label.copy(fontSize = 10.sp), color = p.onFrameOf(platform))
    }
}
