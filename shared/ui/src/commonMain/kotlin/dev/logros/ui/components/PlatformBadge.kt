package dev.logros.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.logros.core.model.Platform
import dev.logros.ui.games.platformBadge
import dev.logros.ui.theme.LogrosColors

@Composable
fun PlatformBadge(platform: Platform, modifier: Modifier = Modifier, size: Dp = 30.dp) {
    val shape = RoundedCornerShape(8.dp)
    val (bg, fg) = when (platform) {
        Platform.PSN -> LogrosColors.PsnBg to Color.White
        Platform.STEAM -> LogrosColors.SteamBg to LogrosColors.SteamFg
        Platform.RETROACHIEVEMENTS -> LogrosColors.RaBg to LogrosColors.RaFg
        Platform.XBOX -> LogrosColors.XboxBg to Color.White
    }
    var m = modifier.size(size).background(bg, shape)
    if (platform == Platform.STEAM) m = m.border(1.dp, LogrosColors.SteamFg, shape)
    Box(m, contentAlignment = Alignment.Center) {
        Text(platformBadge(platform), color = fg, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
    }
}
