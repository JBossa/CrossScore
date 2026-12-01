package dev.logros.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.logros.core.model.Platform
import dev.logros.core.model.Tier
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.LogrosPalette
import dev.logros.ui.theme.paletteFor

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

/** Vector de marca de cada plataforma (24×24, monocromo para teñirse sobre el color de la plataforma). */
fun platformLogoVector(platform: Platform): ImageVector = when (platform) {
    Platform.PSN -> PlayStationLogo
    Platform.STEAM -> SteamLogo
    Platform.XBOX -> XboxLogo
    Platform.RETROACHIEVEMENTS -> RetroAchievementsLogo
}

/** Vector de trofeo diferenciado por calidad (Platino, Oro, Plata, Bronce). */
fun trophyTierVector(tier: Tier): ImageVector = when (tier) {
    Tier.PLATINUM -> PlatinumTrophyVector
    Tier.GOLD -> GoldTrophyVector
    Tier.SILVER -> SilverTrophyVector
    Tier.BRONZE -> BronzeTrophyVector
}

/** Icono vectorial de un trofeo de PlayStation con color según su calidad. */
@Composable
fun TrophyTierIcon(
    tier: Tier,
    modifier: Modifier = Modifier,
    size: Dp = 16.dp,
    tint: Color? = null,
    contentDescription: String? = null,
) {
    val color = tint ?: trophyTierColor(tier, Logros.palette)
    Icon(
        imageVector = trophyTierVector(tier),
        contentDescription = contentDescription,
        tint = color,
        modifier = modifier.size(size),
    )
}

/**
 * Insignia circular oscura con borde metálico y copa vectorial para superponer sobre carátulas o logros de PSN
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
        Icon(
            imageVector = trophyTierVector(tier),
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(size * 0.68f),
        )
    }
}

private val PlayStationLogo: ImageVector by lazy {
    ImageVector.Builder(
        name = "PlatformPlayStation",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        // Columna vertical de la P + bucle derecho superior
        path(fill = SolidColor(Color.White)) {
            moveTo(9.4f, 3.2f)
            lineTo(9.4f, 19.8f)
            lineTo(12.5f, 20.8f)
            lineTo(12.5f, 7.2f)
            curveTo(12.5f, 6.2f, 13.0f, 5.7f, 13.9f, 6.0f)
            curveTo(15.1f, 6.4f, 15.6f, 7.5f, 15.6f, 9.2f)
            curveTo(15.6f, 11.0f, 14.9f, 11.9f, 13.5f, 11.6f)
            lineTo(13.5f, 14.5f)
            curveTo(16.6f, 15.4f, 18.8f, 13.8f, 18.8f, 10.2f)
            curveTo(18.8f, 6.9f, 16.9f, 4.9f, 13.1f, 3.8f)
            close()
        }
        // Ala izquierda de la S en perspectiva
        path(fill = SolidColor(Color.White)) {
            moveTo(8.4f, 13.6f)
            lineTo(3.2f, 15.4f)
            curveTo(1.7f, 16.0f, 1.5f, 17.5f, 2.7f, 18.2f)
            curveTo(3.9f, 18.9f, 5.7f, 18.8f, 7.6f, 18.2f)
            lineTo(8.4f, 17.9f)
            lineTo(8.4f, 15.7f)
            lineTo(6.1f, 16.5f)
            curveTo(5.3f, 16.7f, 4.8f, 16.6f, 4.9f, 16.2f)
            curveTo(5.0f, 15.8f, 5.6f, 15.6f, 6.3f, 15.3f)
            lineTo(8.4f, 14.6f)
            close()
        }
        // Ala derecha de la S en perspectiva
        path(fill = SolidColor(Color.White)) {
            moveTo(13.5f, 16.1f)
            lineTo(13.5f, 18.4f)
            lineTo(16.4f, 17.4f)
            curveTo(17.2f, 17.1f, 17.9f, 17.2f, 17.8f, 17.7f)
            curveTo(17.7f, 18.1f, 17.1f, 18.4f, 16.2f, 18.7f)
            lineTo(13.5f, 19.6f)
            lineTo(13.5f, 21.3f)
            lineTo(19.6f, 19.1f)
            curveTo(21.4f, 18.4f, 22.1f, 16.9f, 20.6f, 15.8f)
            curveTo(19.3f, 14.9f, 17.0f, 14.9f, 14.7f, 15.7f)
            close()
        }
    }.build()
}

private val SteamLogo: ImageVector by lazy {
    ImageVector.Builder(
        name = "PlatformSteam",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        // Círculo exterior con biela recortada (path fill EvenOdd para anillos nítidos)
        path(fill = SolidColor(Color.White), pathFillType = PathFillType.EvenOdd) {
            // Anillo exterior completo
            moveTo(12f, 2.2f)
            curveTo(6.6f, 2.2f, 2.2f, 6.6f, 2.2f, 12f)
            curveTo(2.2f, 12.6f, 2.25f, 13.15f, 2.36f, 13.7f)
            lineTo(7.4f, 15.8f)
            curveTo(8.1f, 15.25f, 9.0f, 14.95f, 9.95f, 15.05f)
            lineTo(12.3f, 11.6f)
            curveTo(12.25f, 11.4f, 12.2f, 11.15f, 12.2f, 10.9f)
            curveTo(12.2f, 8.85f, 13.85f, 7.2f, 15.9f, 7.2f)
            curveTo(17.95f, 7.2f, 19.6f, 8.85f, 19.6f, 10.9f)
            curveTo(19.6f, 12.95f, 17.95f, 14.6f, 15.9f, 14.6f)
            curveTo(15.75f, 14.6f, 15.6f, 14.58f, 15.45f, 14.56f)
            lineTo(12.1f, 16.95f)
            curveTo(12.15f, 17.15f, 12.18f, 17.38f, 12.18f, 17.6f)
            curveTo(12.18f, 19.25f, 10.85f, 20.6f, 9.2f, 20.6f)
            curveTo(7.75f, 20.6f, 6.55f, 19.58f, 6.28f, 18.2f)
            lineTo(3.15f, 16.9f)
            curveTo(4.75f, 19.8f, 8.1f, 21.8f, 12f, 21.8f)
            curveTo(17.4f, 21.8f, 21.8f, 17.4f, 21.8f, 12f)
            curveTo(21.8f, 6.6f, 17.4f, 2.2f, 12f, 2.2f)
            close()
            // Agujero superior derecho de la rueda de Steam
            moveTo(15.9f, 8.7f)
            curveTo(14.7f, 8.7f, 13.7f, 9.7f, 13.7f, 10.9f)
            curveTo(13.7f, 12.1f, 14.7f, 13.1f, 15.9f, 13.1f)
            curveTo(17.1f, 13.1f, 18.1f, 12.1f, 18.1f, 10.9f)
            curveTo(18.1f, 9.7f, 17.1f, 8.7f, 15.9f, 8.7f)
            close()
        }
        // Punto central superior derecho
        path(fill = SolidColor(Color.White)) {
            moveTo(15.9f, 9.5f)
            curveTo(16.67f, 9.5f, 17.3f, 10.13f, 17.3f, 10.9f)
            curveTo(17.3f, 11.67f, 16.67f, 12.3f, 15.9f, 12.3f)
            curveTo(15.13f, 12.3f, 14.5f, 11.67f, 14.5f, 10.9f)
            curveTo(14.5f, 10.13f, 15.13f, 9.5f, 15.9f, 9.5f)
            close()
        }
        // Pivote inferior izquierdo
        path(fill = SolidColor(Color.White)) {
            moveTo(9.2f, 16.1f)
            curveTo(10.03f, 16.1f, 10.7f, 16.77f, 10.7f, 17.6f)
            curveTo(10.7f, 18.43f, 10.03f, 19.1f, 9.2f, 19.1f)
            curveTo(8.37f, 19.1f, 7.7f, 18.43f, 7.7f, 17.6f)
            curveTo(7.7f, 16.77f, 8.37f, 16.1f, 9.2f, 16.1f)
            close()
        }
    }.build()
}

private val XboxLogo: ImageVector by lazy {
    ImageVector.Builder(
        name = "PlatformXbox",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        // Esfera con X en trazo limpio (borde circular + dos arcos cruzados)
        path(
            stroke = SolidColor(Color.White),
            strokeLineWidth = 2.0f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(12f, 2.8f)
            curveTo(17.08f, 2.8f, 21.2f, 6.92f, 21.2f, 12f)
            curveTo(21.2f, 17.08f, 17.08f, 21.2f, 12f, 21.2f)
            curveTo(6.92f, 21.2f, 2.8f, 17.08f, 2.8f, 12f)
            curveTo(2.8f, 6.92f, 6.92f, 2.8f, 12f, 2.8f)
            close()
        }
        path(
            stroke = SolidColor(Color.White),
            strokeLineWidth = 2.3f,
            strokeLineCap = StrokeCap.Round,
        ) {
            moveTo(6.4f, 6.2f)
            curveTo(10.2f, 8.6f, 14.1f, 12.6f, 17.7f, 17.8f)
        }
        path(
            stroke = SolidColor(Color.White),
            strokeLineWidth = 2.3f,
            strokeLineCap = StrokeCap.Round,
        ) {
            moveTo(17.6f, 6.2f)
            curveTo(13.8f, 8.6f, 9.9f, 12.6f, 6.3f, 17.8f)
        }
    }.build()
}

private val RetroAchievementsLogo: ImageVector by lazy {
    ImageVector.Builder(
        name = "PlatformRetroAchievements",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        // Escudo retro con estrella interior (evoca logros/maestría clásica)
        path(fill = SolidColor(Color.White), pathFillType = PathFillType.EvenOdd) {
            moveTo(12f, 2.4f)
            lineTo(20.0f, 5.4f)
            lineTo(20.0f, 11.4f)
            curveTo(20.0f, 16.4f, 16.6f, 20.1f, 12f, 21.8f)
            curveTo(7.4f, 20.1f, 4.0f, 16.4f, 4.0f, 11.4f)
            lineTo(4.0f, 5.4f)
            close()
            // Estrella central recortada
            moveTo(12f, 6.8f)
            lineTo(13.45f, 10.05f)
            lineTo(17.0f, 10.45f)
            lineTo(14.35f, 12.8f)
            lineTo(15.1f, 16.3f)
            lineTo(12f, 14.5f)
            lineTo(8.9f, 16.3f)
            lineTo(9.65f, 12.8f)
            lineTo(7.0f, 10.45f)
            lineTo(10.55f, 10.05f)
            close()
        }
    }.build()
}

/** Platino: cáliz alto con corona superior, asas abiertas y rombo interior. */
private val PlatinumTrophyVector: ImageVector by lazy {
    ImageVector.Builder(
        name = "TrophyPlatinum",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.White), pathFillType = PathFillType.EvenOdd) {
            // Copa alta con asas estilizadas y base escalonada
            moveTo(7.2f, 3.0f)
            lineTo(16.8f, 3.0f)
            lineTo(16.8f, 5.2f)
            lineTo(20.0f, 5.2f)
            curveTo(20.6f, 5.2f, 21.0f, 5.7f, 20.9f, 6.3f)
            curveTo(20.4f, 9.6f, 18.6f, 11.8f, 16.1f, 12.4f)
            curveTo(15.4f, 13.8f, 14.3f, 14.8f, 13.2f, 15.2f)
            lineTo(13.2f, 18.0f)
            lineTo(16.4f, 18.0f)
            lineTo(17.2f, 20.8f)
            lineTo(6.8f, 20.8f)
            lineTo(7.6f, 18.0f)
            lineTo(10.8f, 18.0f)
            lineTo(10.8f, 15.2f)
            curveTo(9.7f, 14.8f, 8.6f, 13.8f, 7.9f, 12.4f)
            curveTo(5.4f, 11.8f, 3.6f, 9.6f, 3.1f, 6.3f)
            curveTo(3.0f, 5.7f, 3.4f, 5.2f, 4.0f, 5.2f)
            lineTo(7.2f, 5.2f)
            close()
            // Hueco asa izquierda
            moveTo(5.2f, 6.9f)
            curveTo(5.6f, 8.8f, 6.5f, 10.1f, 7.5f, 10.5f)
            lineTo(7.3f, 6.9f)
            close()
            // Hueco asa derecha
            moveTo(18.8f, 6.9f)
            lineTo(16.7f, 6.9f)
            lineTo(16.5f, 10.5f)
            curveTo(17.5f, 10.1f, 18.4f, 8.8f, 18.8f, 6.9f)
            close()
            // Rombo/estrella central característico del Platino
            moveTo(12.0f, 5.6f)
            lineTo(14.1f, 8.7f)
            lineTo(12.0f, 11.8f)
            lineTo(9.9f, 8.7f)
            close()
        }
    }.build()
}

/** Oro: copa clásica ancha de campeonato con estrella interior y pedestal robusto. */
private val GoldTrophyVector: ImageVector by lazy {
    ImageVector.Builder(
        name = "TrophyGold",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.White), pathFillType = PathFillType.EvenOdd) {
            moveTo(6.5f, 3.5f)
            lineTo(17.5f, 3.5f)
            lineTo(17.5f, 5.5f)
            lineTo(20.5f, 5.5f)
            lineTo(20.5f, 8.2f)
            curveTo(20.5f, 10.7f, 18.7f, 12.6f, 16.2f, 12.9f)
            curveTo(15.4f, 14.3f, 14.4f, 15.1f, 13.3f, 15.5f)
            lineTo(13.3f, 18.2f)
            lineTo(16.5f, 18.2f)
            lineTo(16.5f, 20.6f)
            lineTo(7.5f, 20.6f)
            lineTo(7.5f, 18.2f)
            lineTo(10.7f, 18.2f)
            lineTo(10.7f, 15.5f)
            curveTo(9.6f, 15.1f, 8.6f, 14.3f, 7.8f, 12.9f)
            curveTo(5.3f, 12.6f, 3.5f, 10.7f, 3.5f, 8.2f)
            lineTo(3.5f, 5.5f)
            lineTo(6.5f, 5.5f)
            close()
            // Hueco asa izquierda
            moveTo(5.3f, 7.2f)
            lineTo(5.3f, 8.2f)
            curveTo(5.3f, 9.6f, 6.2f, 10.7f, 7.3f, 11.0f)
            lineTo(7.0f, 7.2f)
            close()
            // Hueco asa derecha
            moveTo(18.7f, 7.2f)
            lineTo(17.0f, 7.2f)
            lineTo(16.7f, 11.0f)
            curveTo(17.8f, 10.7f, 18.7f, 9.6f, 18.7f, 8.2f)
            close()
            // Banda de brillo en la copa
            moveTo(12.0f, 6.2f)
            lineTo(12.9f, 8.2f)
            lineTo(15.0f, 8.4f)
            lineTo(13.4f, 9.8f)
            lineTo(13.9f, 11.9f)
            lineTo(12.0f, 10.8f)
            lineTo(10.1f, 11.9f)
            lineTo(10.6f, 9.8f)
            lineTo(9.0f, 8.4f)
            lineTo(11.1f, 8.2f)
            close()
        }
    }.build()
}

/** Plata: copa estilizada con anillo central y asas limpias. */
private val SilverTrophyVector: ImageVector by lazy {
    ImageVector.Builder(
        name = "TrophySilver",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.White), pathFillType = PathFillType.EvenOdd) {
            moveTo(7.2f, 4.0f)
            lineTo(16.8f, 4.0f)
            lineTo(16.8f, 6.0f)
            lineTo(19.6f, 6.0f)
            lineTo(19.6f, 8.5f)
            curveTo(19.6f, 10.8f, 18.0f, 12.5f, 15.8f, 12.8f)
            curveTo(15.0f, 14.1f, 14.1f, 14.9f, 13.1f, 15.3f)
            lineTo(13.1f, 18.3f)
            lineTo(16.0f, 18.3f)
            lineTo(16.0f, 20.5f)
            lineTo(8.0f, 20.5f)
            lineTo(8.0f, 18.3f)
            lineTo(10.9f, 18.3f)
            lineTo(10.9f, 15.3f)
            curveTo(9.9f, 14.9f, 9.0f, 14.1f, 8.2f, 12.8f)
            curveTo(6.0f, 12.5f, 4.4f, 10.8f, 4.4f, 8.5f)
            lineTo(4.4f, 6.0f)
            lineTo(7.2f, 6.0f)
            close()
            moveTo(6.1f, 7.6f)
            lineTo(6.1f, 8.5f)
            curveTo(6.1f, 9.7f, 6.8f, 10.6f, 7.8f, 10.9f)
            lineTo(7.6f, 7.6f)
            close()
            moveTo(17.9f, 7.6f)
            lineTo(16.4f, 7.6f)
            lineTo(16.2f, 10.9f)
            curveTo(17.2f, 10.6f, 17.9f, 9.7f, 17.9f, 8.5f)
            close()
            // Franja horizontal de copa de plata
            moveTo(9.2f, 8.2f)
            lineTo(14.8f, 8.2f)
            lineTo(14.8f, 9.7f)
            lineTo(9.2f, 9.7f)
            close()
        }
    }.build()
}

/** Bronce: copa sólida compacta sin recorte central, fácil de distinguir de Plata y Oro. */
private val BronzeTrophyVector: ImageVector by lazy {
    ImageVector.Builder(
        name = "TrophyBronze",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.White), pathFillType = PathFillType.EvenOdd) {
            moveTo(7.6f, 4.6f)
            lineTo(16.4f, 4.6f)
            lineTo(16.4f, 6.6f)
            lineTo(19.0f, 6.6f)
            lineTo(19.0f, 8.8f)
            curveTo(19.0f, 10.9f, 17.5f, 12.4f, 15.5f, 12.7f)
            curveTo(14.8f, 13.9f, 13.9f, 14.7f, 13.0f, 15.1f)
            lineTo(13.0f, 18.2f)
            lineTo(15.6f, 18.2f)
            lineTo(15.6f, 20.4f)
            lineTo(8.4f, 20.4f)
            lineTo(8.4f, 18.2f)
            lineTo(11.0f, 18.2f)
            lineTo(11.0f, 15.1f)
            curveTo(10.1f, 14.7f, 9.2f, 13.9f, 8.5f, 12.7f)
            curveTo(6.5f, 12.4f, 5.0f, 10.9f, 5.0f, 8.8f)
            lineTo(5.0f, 6.6f)
            lineTo(7.6f, 6.6f)
            close()
            moveTo(6.6f, 8.1f)
            lineTo(6.6f, 8.8f)
            curveTo(6.6f, 9.8f, 7.2f, 10.6f, 8.1f, 10.9f)
            lineTo(7.9f, 8.1f)
            close()
            moveTo(17.4f, 8.1f)
            lineTo(16.1f, 8.1f)
            lineTo(15.9f, 10.9f)
            curveTo(16.8f, 10.6f, 17.4f, 9.8f, 17.4f, 8.8f)
            close()
        }
    }.build()
}
