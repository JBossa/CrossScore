package dev.logros.ui.design

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.logros.core.model.Platform
import dev.logros.core.model.Tier
import dev.logros.ui.resources.Res
import dev.logros.ui.resources.guide_powerpyx
import dev.logros.ui.resources.platform_playstation
import dev.logros.ui.resources.platform_retroachievements
import dev.logros.ui.resources.platform_steam
import dev.logros.ui.resources.platform_xbox
import dev.logros.ui.resources.trophy_bronce
import dev.logros.ui.resources.trophy_oro
import dev.logros.ui.resources.trophy_plata
import dev.logros.ui.resources.trophy_platino
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.LogrosPalette
import dev.logros.ui.theme.paletteFor
import org.jetbrains.compose.resources.painterResource

@Composable
internal fun PlatformLogo(platform: Platform, modifier: Modifier = Modifier, tint: Color? = Logros.palette.text) {
    val resource = when (platform) {
        Platform.PSN -> Res.drawable.platform_playstation
        Platform.STEAM -> Res.drawable.platform_steam
        Platform.XBOX -> Res.drawable.platform_xbox
        Platform.RETROACHIEVEMENTS -> Res.drawable.platform_retroachievements
    }
    Image(painterResource(resource), contentDescription = null, modifier = modifier, colorFilter = tint?.let { ColorFilter.tint(it) })
}

@Composable
internal fun PowerPyxLogo(modifier: Modifier = Modifier) {
    Image(painterResource(Res.drawable.guide_powerpyx), contentDescription = null, modifier = modifier)
}

/** Nombre legible de cada calidad de trofeo de PlayStation. */
fun trophyTierLabel(tier: Tier): String = when (tier) {
    Tier.PLATINUM -> "Platino"
    Tier.GOLD -> "Oro"
    Tier.SILVER -> "Plata"
    Tier.BRONZE -> "Bronce"
}

/** Color de acento de cada tipo de trofeo en la paleta activa. */
fun trophyTierColor(tier: Tier, palette: LogrosPalette): Color = when (tier) {
    Tier.PLATINUM -> palette.platinum
    Tier.GOLD -> palette.gold
    Tier.SILVER -> palette.silver
    Tier.BRONZE -> palette.bronze
}

/** Icono de un trofeo de PlayStation con su acabado original o con el color del contexto. */
@Composable
fun TrophyTierIcon(
    tier: Tier,
    modifier: Modifier = Modifier,
    size: Dp = 16.dp,
    tint: Color? = null,
    contentDescription: String? = null,
) {
    val resource = when (tier) {
        Tier.PLATINUM -> Res.drawable.trophy_platino
        Tier.GOLD -> Res.drawable.trophy_oro
        Tier.SILVER -> Res.drawable.trophy_plata
        Tier.BRONZE -> Res.drawable.trophy_bronce
    }
    Image(
        painter = painterResource(resource),
        contentDescription = contentDescription,
        colorFilter = tint?.let { ColorFilter.tint(it) },
        modifier = modifier.size(size),
    )
}

/**
 * Insignia circular oscura con borde metálico para superponer sobre carátulas o logros de PSN
 * (mantiene contraste alto tanto sobre arte claro como oscuro).
 */
@Composable
fun TrophyTierBadge(
    tier: Tier,
    modifier: Modifier = Modifier,
    size: Dp = 20.dp,
) {
    val accent = Logros.palette.accent
    val dark = remember(accent) { paletteFor(dark = true, accent = accent) }
    val color = trophyTierColor(tier, dark)
    val label = trophyTierLabel(tier)
    Box(
        modifier
            .size(size)
            .background(dark.background.copy(alpha = 0.92f), CircleShape)
            .border(1.2.dp, color, CircleShape)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        TrophyTierIcon(tier, size = size * 0.75f)
    }
}
