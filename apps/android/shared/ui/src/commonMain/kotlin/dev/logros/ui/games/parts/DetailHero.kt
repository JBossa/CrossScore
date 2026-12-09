package dev.logros.ui.games.parts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.logros.core.model.Tier
import dev.logros.ui.design.Pill
import dev.logros.ui.design.PillEmphasis
import dev.logros.ui.design.PlatformTag
import dev.logros.ui.design.TrophyTierIcon
import dev.logros.ui.design.glass
import dev.logros.ui.design.trophyTierLabel
import dev.logros.ui.games.DetailHeader
import dev.logros.ui.games.catalog.GameCatalogInfo
import dev.logros.ui.theme.LocalPalette
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PanelShape
import dev.logros.ui.theme.PillShape
import dev.logros.ui.theme.TileShape
import dev.logros.ui.theme.paletteFor
import dev.logros.ui.theme.lineOf
import kotlin.math.roundToInt

/**
 * Cabecera panorámica del detalle de juego: siempre en paleta oscura (como el destacado del Inicio) para que el arte
 * y los logos de SteamGridDB mantengan contraste en ambos modos.
 */
@Composable
fun DetailHero(
    header: DetailHeader,
    modifier: Modifier = Modifier,
    catalog: GameCatalogInfo = GameCatalogInfo(),
    banner: String? = null,
) {
    val accent = Logros.palette.accent
    val stage = remember(accent) { paletteFor(dark = true, accent = accent) }
    CompositionLocalProvider(LocalPalette provides stage, LocalContentColor provides stage.text) {
        BoxWithConstraints(
            modifier
                .fillMaxWidth()
                .clip(PanelShape)
                .background(stage.background)
                .border(1.dp, stage.border, PanelShape),
        ) {
            val heroHeight = maxHeight
            val compact = heroHeight < 170.dp
            val covers = listOfNotNull(
                header.coverArtUrl?.let { ArtworkSource(it) },
                header.coverUrl?.let { ArtworkSource(it, fit = true) },
                catalog.nativeCoverUrl?.let { ArtworkSource(it, fit = true) },
                catalog.igdbCoverUrl?.let { ArtworkSource(it) },
            ).distinctBy { it.url }
            val banners = listOfNotNull(banner, header.heroUrl, catalog.nativeHeroUrl, catalog.igdbHeroUrl)
            HeroBackdrop((banners.map { ArtworkSource(it) } + covers).distinctBy { it.url }, stage.lineOf(header.platform))
            HeroScrim(stage.background)
            Row(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = if (compact) 16.dp else 22.dp, vertical = if (compact) 12.dp else 18.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (covers.isNotEmpty() && heroHeight >= 96.dp) {
                    GameArtwork(covers, Modifier.heightIn(max = if (compact) 100.dp else 155.dp)
                        .aspectRatio(2f / 3f, matchHeightConstraintsFirst = true).clip(TileShape))
                }
                Column(
                    Modifier.weight(1f).fillMaxHeight(),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        HeroTitle(header.title, header.logoUrl, compact)
                        if (header.subtitle.isNotBlank()) {
                            Text(header.subtitle, style = Logros.type.label, color = stage.textMuted,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        val activity = listOfNotNull(
                            header.playtimeText?.let { "$it de juego" },
                            header.lastPlayedText?.let { "Última partida $it" },
                        ).joinToString(" · ")
                        if (activity.isNotEmpty() && heroHeight >= 118.dp) {
                            Text(activity, style = Logros.type.label, color = stage.textMuted,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PlatformTag(header.platform)
                        header.percent?.let { pct -> Pill("${pct.roundToInt()}%", emphasis = PillEmphasis.ACCENT) }
                        if (header.total.total > 0) Pill("${header.total.earned}/${header.totalText}")
                        header.hardcore?.takeIf { it.earned > 0 }?.let { Pill("Hardcore ${it.earned}/${it.total}") }
                        header.pointsText?.let { Pill(it) }
                        HeroTierCounts(header.earnedByTier)
                        header.rank?.let { Pill(it.name) }
                        header.completionText?.let { Pill(it) }
                        header.secondaryCompletionText?.let { Pill(it) }
                    }
                }
            }
        }
    }
}

@Composable
private fun BoxScope.HeroBackdrop(sources: List<ArtworkSource>, fill: Color) {
    Box(
        Modifier.matchParentSize().drawBehind {
            drawRect(
                Brush.radialGradient(
                    0f to fill.copy(alpha = 0.75f),
                    0.5f to fill.copy(alpha = 0.28f),
                    1f to fill.copy(alpha = 0f),
                    center = Offset(size.width * 0.8f, size.height * 0.1f),
                    radius = size.width * 0.6f,
                ),
            )
        },
    )
    GameArtwork(sources, Modifier.fillMaxHeight().fillMaxWidth(0.75f).align(Alignment.CenterEnd))
}

@Composable
private fun BoxScope.HeroScrim(bg: Color) {
    Box(
        Modifier.matchParentSize().drawBehind {
            drawRect(
                Brush.horizontalGradient(
                    0f to bg,
                    0.38f to bg.copy(alpha = 0.88f),
                    0.72f to bg.copy(alpha = 0.45f),
                    1f to bg.copy(alpha = 0.15f),
                ),
            )
            drawRect(
                Brush.verticalGradient(
                    0f to bg.copy(alpha = 0.12f),
                    0.65f to bg.copy(alpha = 0.35f),
                    1f to bg.copy(alpha = 0.86f),
                ),
            )
        },
    )
}

@Composable
private fun HeroTitle(title: String, logoUrl: String?, compact: Boolean) {
    var logoFailed by remember(logoUrl) { mutableStateOf(false) }
    if (logoUrl != null && !logoFailed) {
        AsyncImage(
            model = logoUrl,
            contentDescription = title,
            modifier = Modifier
                .widthIn(max = if (compact) 220.dp else 300.dp)
                .heightIn(max = if (compact) 48.dp else 72.dp),
            contentScale = ContentScale.Fit,
            alignment = Alignment.CenterStart,
            onError = { logoFailed = true },
        )
    } else {
        Text(
            title,
            style = if (compact) Logros.type.title.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold) else Logros.type.display,
            color = Logros.palette.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HeroTierCounts(counts: Map<Tier, Int>) {
    val p = Logros.palette
    val items = listOf(
        Tier.PLATINUM to p.platinum,
        Tier.GOLD to p.gold,
        Tier.SILVER to p.silver,
        Tier.BRONZE to p.bronze,
    ).mapNotNull { (tier, color) -> counts[tier]?.let { Triple(tier, it, color) } }
    if (items.isEmpty()) return
    Row(
        Modifier.glass(PillShape).padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for ((tier, count, color) in items) {
            Row(
                Modifier.semantics(mergeDescendants = true) { contentDescription = "${trophyTierLabel(tier)}: $count" },
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TrophyTierIcon(tier, size = 14.dp, tint = color)
                Text("$count", style = Logros.type.label, color = color)
            }
        }
    }
}
