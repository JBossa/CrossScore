package dev.logros.ui.secondary

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.logros.core.model.AchievementKey
import dev.logros.core.model.Platform
import dev.logros.ui.components.ProgressBar
import dev.logros.ui.design.GlassPanel
import dev.logros.ui.design.LogrosIcons
import dev.logros.ui.design.PlatformTag
import dev.logros.ui.games.AchievementRowUi
import dev.logros.ui.games.DetailHeader
import dev.logros.ui.games.DetailUi
import dev.logros.ui.games.GameRowUi
import dev.logros.ui.games.parts.AchievementBadge
import dev.logros.ui.games.parts.ArtworkSource
import dev.logros.ui.games.parts.GameArtwork
import dev.logros.ui.games.parts.GameProgressBar
import dev.logros.ui.games.parts.groupProgressLabel
import dev.logros.ui.sync.percentLabel
import dev.logros.ui.sync.platformLabel
import dev.logros.ui.theme.LocalPalette
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.TileShape
import dev.logros.ui.theme.paletteFor

@Composable
internal fun CompanionSelection(content: CompanionContent, wide: Boolean) {
    val detail = content.detail
    val libraryGame = content.libraryGame
    when {
        content.detailKey != null && detail == null -> CompanionNotice("Cargando juego…")
        content.detailKey != null && detail != null -> CompanionPanes(
            wide,
            primary = { DetailProgress(detail) },
            secondary = { AchievementPanel(detail, content.selectedAchievement) },
        )
        libraryGame != null -> CompanionPanes(
            wide,
            primary = { GamePanel(libraryGame) },
            secondary = { GameProgress(libraryGame) },
        )
    }
}

@Composable
private fun GamePanel(game: GameRowUi) {
    val p = Logros.palette
    GlassPanel(Modifier.fillMaxWidth(), padding = 13.dp) {
        Column(Modifier.fillMaxWidth()) {
            CompanionPlatform(game.platform)
            Text(
                game.title, Modifier.padding(top = 5.dp, bottom = 11.dp), style = Logros.type.title,
                color = p.text, maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
            val sources = listOfNotNull(
                game.coverArtUrl?.let { ArtworkSource(it) },
                game.coverUrl?.let { ArtworkSource(it, fit = true) },
                game.igdbCoverUrl?.let { ArtworkSource(it) },
            ).distinctBy { it.url }
            GameArtwork(sources, Modifier.align(Alignment.CenterHorizontally).size(114.dp, 171.dp).clip(TileShape)) {
                Box(Modifier.fillMaxSize().background(p.surfaceRaised), contentAlignment = Alignment.Center) {
                    Icon(LogrosIcons.Games, null, tint = p.textMuted, modifier = Modifier.size(30.dp))
                }
            }
        }
    }
}

@Composable
private fun GameProgress(game: GameRowUi) {
    val p = Logros.palette
    GlassPanel(Modifier.fillMaxWidth(), padding = 14.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CompanionPanelTitle("Progreso")
            Text(percentLabel(game.percent), style = Logros.type.number, color = p.accentLine)
            GameProgressBar(game.progressSegments, game.platform)
            CompanionMessage(game.progressText)
        }
    }
    val details = listOfNotNull(game.playtimeText, game.completionText)
    if (details.isNotEmpty()) {
        GlassPanel(Modifier.fillMaxWidth(), padding = 14.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                details.forEach { CompanionMessage(it) }
            }
        }
    }
}

@Composable
private fun DetailProgress(detail: DetailUi) {
    val p = Logros.palette
    val header = detail.header
    val group = detail.tabs.getOrNull(detail.selectedTab)
    val percent = group?.progress?.percent ?: header.percent
    val line = if (group?.completed == true) p.success else p.accentLine
    DetailBanner(header)
    GlassPanel(Modifier.fillMaxWidth(), padding = 13.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(group?.title ?: "Progreso", style = Logros.type.label, color = p.textMuted)
            Text(percentLabel(percent), style = Logros.type.number, color = line)
            ProgressBar(((percent ?: 0.0) / 100).toFloat().coerceIn(0f, 1f), color = line, trackColor = p.track)
            CompanionMessage(
                if (group == null) "${header.total.earned}/${header.total.total}"
                else groupProgressLabel(group, header.platform),
            )
        }
    }
}

@Composable
private fun DetailBanner(header: DetailHeader) {
    val accent = Logros.palette.accent
    val stage = remember(accent) { paletteFor(dark = true, accent = accent) }
    CompositionLocalProvider(LocalPalette provides stage) {
        GlassPanel(Modifier.fillMaxWidth(), padding = 0.dp) {
            Box(Modifier.fillMaxWidth().defaultMinSize(minHeight = 122.dp)) {
                val sources = listOfNotNull(header.heroUrl?.let { ArtworkSource(it) })
                GameArtwork(sources, Modifier.matchParentSize()) {}
                Box(
                    Modifier.matchParentSize().background(
                        Brush.verticalGradient(0f to stage.background.copy(alpha = 0.15f), 1f to stage.background),
                    ),
                )
                Column(
                    Modifier.align(Alignment.BottomStart).padding(13.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    CompanionPlatform(header.platform)
                    CompanionPanelTitle(header.title)
                }
            }
        }
    }
}

@Composable
private fun AchievementPanel(detail: DetailUi, selected: AchievementKey?) {
    val p = Logros.palette
    val row = detail.rows.firstOrNull { it.key == selected } ?: detail.rows.firstOrNull()
    GlassPanel(Modifier.fillMaxWidth(), padding = 14.dp) {
        if (row == null) {
            CompanionMessage(
                if (detail.hasDetail) "No hay logros visibles en este grupo."
                else "Aún no hay logros sincronizados para este juego.",
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Logro seleccionado", style = Logros.type.label, color = p.textMuted)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AchievementBadge(row, 44.dp)
                    Text(row.name, style = Logros.type.title, color = p.text)
                }
                CompanionMessage(if (row.masked) "Puedes revelar este logro desde la pantalla principal." else row.description)
                AchievementFacts(row)
            }
        }
    }
}

@Composable
private fun AchievementFacts(row: AchievementRowUi) {
    val facts = listOfNotNull(
        row.timeText ?: "Pendiente".takeUnless { row.earned },
        "Hardcore".takeIf { row.hardcore },
        row.rarityText.takeIf { row.rarityPercent != null },
        row.pointsText,
    ).filter { it.isNotBlank() }
    if (facts.isNotEmpty()) {
        HorizontalDivider(color = Logros.palette.border)
        CompanionMessage(facts.joinToString(" · "))
    }
}

@Composable
private fun CompanionPlatform(platform: Platform) {
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        PlatformTag(platform, size = 17.dp)
        Text(platformLabel(platform), style = Logros.type.label, color = Logros.palette.textMuted)
    }
}
