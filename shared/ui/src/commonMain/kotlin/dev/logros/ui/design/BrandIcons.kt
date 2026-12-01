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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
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

private fun svgVector(name: String, viewport: Float, pathData: String): ImageVector =
    ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = viewport,
        viewportHeight = viewport,
    ).apply {
        addPath(
            pathData = PathParser().parsePathString(pathData).toNodes(),
            fill = SolidColor(Color.White),
        )
    }.build()

/** Logo oficial de PlayStation (Simple Icons, viewBox 0 0 24 24). */
private val PlayStationLogo: ImageVector by lazy {
    svgVector(
        name = "PlatformPlayStation",
        viewport = 24f,
        pathData = "M8.984 2.596v17.547l3.915 1.261V6.688c0-.69.304-1.151.794-.991.636.18.76.814.76 1.505v5.875c2.441 1.193 4.362-.002 4.362-3.152 0-3.237-1.126-4.675-4.438-5.827-1.307-.448-3.728-1.186-5.39-1.502zm4.656 16.241l6.296-2.275c.715-.258.826-.625.246-.818-.586-.192-1.637-.139-2.357.123l-4.205 1.5V14.98l.24-.085s1.201-.42 2.913-.615c1.696-.18 3.785.03 5.437.661 1.848.601 2.04 1.472 1.576 2.072-.465.6-1.622 1.036-1.622 1.036l-8.544 3.107V18.86zM1.807 18.6c-1.9-.545-2.214-1.668-1.352-2.32.801-.586 2.16-1.052 2.16-1.052l5.615-2.013v2.313L4.205 17c-.705.271-.825.632-.239.826.586.195 1.637.15 2.343-.12L8.247 17v2.074c-.12.03-.256.044-.39.073-1.939.331-3.996.196-6.038-.479z",
    )
}

/** Logo oficial de Steam (Simple Icons, viewBox 0 0 24 24). */
private val SteamLogo: ImageVector by lazy {
    svgVector(
        name = "PlatformSteam",
        viewport = 24f,
        pathData = "M11.979 0C5.678 0 .511 4.86.022 11.037l6.432 2.658c.545-.371 1.203-.59 1.912-.59.063 0 .125.004.188.006l2.861-4.142V8.91c0-2.495 2.028-4.524 4.524-4.524 2.494 0 4.524 2.031 4.524 4.527s-2.03 4.525-4.524 4.525h-.105l-4.076 2.911c0 .052.004.105.004.159 0 1.875-1.515 3.396-3.39 3.396-1.635 0-3.016-1.173-3.331-2.727L.436 15.27C1.862 20.307 6.486 24 11.979 24c6.627 0 11.999-5.373 11.999-12S18.605 0 11.979 0zM7.54 18.21l-1.473-.61c.262.543.714.999 1.314 1.25 1.297.539 2.793-.076 3.332-1.375.263-.63.264-1.319.005-1.949s-.75-1.121-1.377-1.383c-.624-.26-1.29-.249-1.878-.03l1.523.63c.956.4 1.409 1.5 1.009 2.455-.397.957-1.497 1.41-2.454 1.012H7.54zm11.415-9.303c0-1.662-1.353-3.015-3.015-3.015-1.665 0-3.015 1.353-3.015 3.015 0 1.665 1.35 3.015 3.015 3.015 1.663 0 3.015-1.35 3.015-3.015zm-5.273-.005c0-1.252 1.013-2.266 2.265-2.266 1.249 0 2.266 1.014 2.266 2.266 0 1.251-1.017 2.265-2.266 2.265-1.253 0-2.265-1.014-2.265-2.265z",
    )
}

/** Logo oficial de Xbox (Bootstrap Icons, viewBox 0 0 16 16). */
private val XboxLogo: ImageVector by lazy {
    svgVector(
        name = "PlatformXbox",
        viewport = 16f,
        pathData = "M7.202 15.967a8 8 0 0 1-3.552-1.26c-.898-.585-1.101-.826-1.101-1.306 0-.965 1.062-2.656 2.879-4.583C6.459 7.723 7.897 6.44 8.052 6.475c.302.068 2.718 2.423 3.622 3.531 1.43 1.753 2.088 3.189 1.754 3.829-.254.486-1.83 1.437-2.987 1.802-.954.301-2.207.429-3.239.33m-5.866-3.57C.589 11.253.212 10.127.03 8.497c-.06-.539-.038-.846.137-1.95.218-1.377 1.002-2.97 1.945-3.95.401-.417.437-.427.926-.263.595.2 1.23.638 2.213 1.528l.574.519-.313.385C4.056 6.553 2.52 9.086 1.94 10.653c-.315.852-.442 1.707-.306 2.063.091.24.007.15-.3-.319Zm13.101.195c.074-.36-.019-1.02-.238-1.687-.473-1.443-2.055-4.128-3.508-5.953l-.457-.575.494-.454c.646-.593 1.095-.948 1.58-1.25.381-.237.927-.448 1.161-.448.145 0 .654.528 1.065 1.104a8.4 8.4 0 0 1 1.343 3.102c.153.728.166 2.286.024 3.012a9.5 9.5 0 0 1-.6 1.893c-.179.393-.624 1.156-.82 1.404-.1.128-.1.127-.043-.148ZM7.335 1.952c-.67-.34-1.704-.705-2.276-.803a4 4 0 0 0-.759-.043c-.471.024-.45 0 .306-.358A7.8 7.8 0 0 1 6.47.128c.8-.169 2.306-.17 3.094-.005.85.18 1.853.552 2.418.9l.168.103-.385-.02c-.766-.038-1.88.27-3.078.853-.361.176-.676.316-.699.312a12 12 0 0 1-.654-.319Z",
    )
}

/** Logo oficial de RetroAchievements (Simple Icons, viewBox 0 0 24 24). */
private val RetroAchievementsLogo: ImageVector by lazy {
    svgVector(
        name = "PlatformRetroAchievements",
        viewport = 24f,
        pathData = "M0 5.389V7.22h4.617l.74-.014a1.6 1.6 0 0 1 .262.008c.061.008.146.024.201.035s.082.015.135.031a2.4 2.4 0 0 1 .44.182 3 3 0 0 1 .312.191 2 2 0 0 1 .25.213c.047.046.1.1.143.147s.076.086.113.138.08.118.111.176q.048.087.08.154c.022.046.043.088.069.153a3 3 0 0 1 .181.672 3 3 0 0 1 .03.453 4 4 0 0 1-.026.357 3 3 0 0 1-.037.225c-.015.066-.03.114-.045.168l-.049.18a2 2 0 0 1-.168.392 2 2 0 0 1-.117.188 6 6 0 0 1-.185.24 2 2 0 0 1-.184.21 3.6 3.6 0 0 1-.43.32 2 2 0 0 1-.234.12 1 1 0 0 1-.182.07 1 1 0 0 1-.199.022l-.174.01.41.726 3.24 5.623 1.823-.007-3.06-5.5q.045-.031.099-.073a2 2 0 0 0 .125-.113c.049-.048.106-.107.158-.162a2 2 0 0 0 .143-.164c.044-.058.086-.123.127-.18.04-.058.08-.109.117-.166q.056-.084.111-.19a8 8 0 0 0 .244-.497 2.5 2.5 0 0 0 .16-.508c.02-.082.033-.157.05-.235q.023-.118.044-.255a4 4 0 0 0 .03-.3c.006-.105.007-.216.01-.316.002-.1.004-.189.003-.297a7 7 0 0 0-.013-.36 4 4 0 0 0-.041-.376 3 3 0 0 0-.075-.34 6 6 0 0 0-.095-.31 4 4 0 0 0-.112-.297 4 4 0 0 0-.164-.348 4 4 0 0 0-.181-.303 4 4 0 0 0-.19-.273A3 3 0 0 0 8.4 6.8a7 7 0 0 0-.25-.246 5 5 0 0 0-.304-.266 4 4 0 0 0-.272-.195 4 4 0 0 0-.271-.168 4 4 0 0 0-.729-.32 6 6 0 0 0-.424-.124 3 3 0 0 0-.345-.062 4 4 0 0 0-.272-.022H.217L.035 5.39zm17.54.01a3 3 0 0 0-.25.013 1 1 0 0 0-.19.035 2 2 0 0 0-.211.073q-.109.043-.221.095a1.5 1.5 0 0 0-.219.114 1.6 1.6 0 0 0-.207.167 3 3 0 0 0-.377.428q-.082.12-.14.233a3 3 0 0 0-.106.248 14 14 0 0 0-.121.334c-.036.107-.068.194-.746 2.101l-2.662 7.494c-.662 1.863-.661 1.864-.656 1.864h.002l.03.002h1.766l3.725-10.633.09-.252q.039-.12.082-.211a.4.4 0 0 1 .11-.14.6.6 0 0 1 .16-.098.8.8 0 0 1 .19-.053 1 1 0 0 1 .206-.006.7.7 0 0 1 .182.047 1 1 0 0 1 .193.092.5.5 0 0 1 .142.138 1 1 0 0 1 .094.198c.028.076.054.163.614 1.72a7065.411 7066 0 0 0 2.742 7.606l-5.578.002-.014 1.584 7.83-.01-4.1-11.613c-.042-.1-.08-.2-.12-.285a2.6 2.6 0 0 0-.264-.45 3 3 0 0 0-.2-.232 2 2 0 0 0-.171-.156 2 2 0 0 0-.207-.16 1 1 0 0 0-.215-.11 3 3 0 0 0-.51-.146 2 2 0 0 0-.283-.034 6 6 0 0 0-.39 0m.17 2.253a.3.3 0 0 0-.073.012.4.4 0 0 0-.102.043.4.4 0 0 0-.144.166 2 2 0 0 0-.055.147l-.066.205-3.407 9.88-.134.366-.047.127h1.681l.795-2.47v.41h4.979l-2.518-7.13c-.513-1.452-.535-1.518-.558-1.562a.24.24 0 0 0-.08-.092 1 1 0 0 0-.112-.065.4.4 0 0 0-.119-.037zM.013 7.678C0 7.676 0 7.674 0 9.494v9.104h1.813V9.506c1.12 0 2.241 0 2.816.002s.605.007.629.015a.1.1 0 0 1 .05.034.2.2 0 0 1 .03.056.4.4 0 0 1 .023.147.4.4 0 0 1-.01.084.2.2 0 0 1-.029.062.2.2 0 0 1-.06.055.3.3 0 0 1-.108.027 2 2 0 0 1-.183.006l-.264.002H2.26v8.6h1.826v-4.573l2.633 4.575h1.927l-3.814-6.711h.365a1 1 0 0 0 .164-.01 3 3 0 0 0 .29-.05 2 2 0 0 0 .265-.089q.125-.05.234-.103.105-.052.196-.115a1.8 1.8 0 0 0 .336-.31c.05-.06.1-.129.144-.189.043-.058.08-.107.113-.166a2 2 0 0 0 .098-.2 3 3 0 0 0 .078-.208 1.5 1.5 0 0 0 .078-.418 4 4 0 0 0-.002-.521 6 6 0 0 0-.02-.24 3 3 0 0 0-.025-.184 1 1 0 0 0-.044-.18 2 2 0 0 0-.086-.21 2 2 0 0 0-.106-.186 3 3 0 0 0-.137-.19 2 2 0 0 0-.136-.148 1 1 0 0 0-.143-.11 4 4 0 0 0-.205-.124 2 2 0 0 0-.207-.106 2 2 0 0 0-.24-.078 2 2 0 0 0-.207-.047l-.127-.018H.076zM17.72 11.59l1.148 3.336H16.7z",
    )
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
