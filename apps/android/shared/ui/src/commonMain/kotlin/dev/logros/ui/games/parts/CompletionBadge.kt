package dev.logros.ui.games.parts

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.logros.core.model.Platform
import dev.logros.ui.resources.Res
import dev.logros.ui.resources.ra_masterizado
import dev.logros.ui.resources.steam_completo
import dev.logros.ui.resources.steam_subset
import dev.logros.ui.resources.trophy_platino
import dev.logros.ui.resources.xbox_mitico
import org.jetbrains.compose.resources.painterResource

@Composable
internal fun CompletionBadge(
    platform: Platform,
    description: String,
    subset: Boolean = false,
    size: Dp = 19.dp,
) {
    val resource = when (platform) {
        Platform.PSN -> Res.drawable.trophy_platino
        Platform.STEAM -> if (subset) Res.drawable.steam_subset else Res.drawable.steam_completo
        Platform.RETROACHIEVEMENTS -> Res.drawable.ra_masterizado
        Platform.XBOX -> Res.drawable.xbox_mitico
    }
    Image(painterResource(resource), description, Modifier.size(size))
}
