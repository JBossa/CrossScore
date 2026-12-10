package dev.logros.ui.secondary

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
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
import dev.logros.ui.components.ProgressRing
import dev.logros.ui.design.GlassPanel
import dev.logros.ui.design.PlatformTag
import dev.logros.ui.games.AchievementRowUi
import dev.logros.ui.games.DetailHeader
import dev.logros.ui.games.DetailUi
import dev.logros.ui.games.GameLibraryEdition
import dev.logros.ui.games.GameRowUi
import dev.logros.ui.games.parts.AchievementBadge
import dev.logros.ui.games.parts.ArtworkSource
import dev.logros.ui.games.parts.ConsoleBadge
import dev.logros.ui.games.parts.ConsoleBadges
import dev.logros.ui.games.parts.GameArtwork
import dev.logros.ui.games.parts.GameProgressBar
import dev.logros.ui.games.parts.consoleBadges
import dev.logros.ui.games.parts.groupProgressLabel
import dev.logros.ui.sync.percentLabel
import dev.logros.ui.sync.platformLabel
import dev.logros.ui.theme.LocalPalette
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PanelShape
import dev.logros.ui.theme.TileShape
import dev.logros.ui.theme.lineOf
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
        libraryGame != null -> LibrarySelection(libraryGame, content, wide)
    }
}

@Composable
private fun LibrarySelection(game: GameRowUi, content: CompanionContent, wide: Boolean) {
    val accent = Logros.palette.accent
    val stage = remember(accent) { paletteFor(dark = true, accent = accent) }
    val sources = listOfNotNull(content.chosenBanner, game.heroUrl, content.fallbackBanner)
        .distinct().map { ArtworkSource(it) }
    val editions = content.libraryEditions.ifEmpty {
        listOf(GameLibraryEdition(game.key, game.subPlatform, game.playtimeText))
    }
    CompositionLocalProvider(LocalPalette provides stage) {
        Box(Modifier.fillMaxSize().clip(PanelShape).background(stage.background)) {
            GameArtwork(sources, Modifier.matchParentSize())
            Box(
                Modifier.matchParentSize().background(
                    Brush.verticalGradient(
                        0f to stage.background.copy(alpha = 0.76f),
                        0.46f to stage.background.copy(alpha = 0.34f),
                        1f to stage.background.copy(alpha = 0.68f),
                    ),
                ),
            )
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(11.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    CompanionPlatform(game.platform)
                    Text(game.title, style = Logros.type.display, color = stage.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (wide) {
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.Top) {
                        Column(Modifier.weight(1.1f)) { GameProgress(game) }
                        Column(Modifier.weight(0.9f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            GamePlatformsAndTime(editions, content.catalogPlatforms)
                        }
                    }
                } else {
                    GameProgress(game)
                    GamePlatformsAndTime(editions, content.catalogPlatforms)
                }
            }
        }
    }
}

@Composable
private fun GameProgress(game: GameRowUi) {
    val p = Logros.palette
    LibraryInfoPanel {
        CompanionPanelTitle("Progreso")
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(percentLabel(game.percent), style = Logros.type.number, color = p.accentLine)
            CompanionMessage(game.progressText)
        }
        if (game.progressSegments.size > 1 || game.progressSegments.any { !it.isBase }) {
            HorizontalDivider(color = p.border)
            game.progressSegments.forEach { subset ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ProgressRing(
                        subset.progress.percent, size = 27.dp, label = null,
                        color = if (subset.completed) p.success else p.lineOf(game.platform),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(subset.name, style = Logros.type.label, color = p.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${subset.progress.earned}/${subset.progress.total} · ${percentLabel(subset.progress.percent)}",
                            style = Logros.type.label, color = p.textMuted,
                        )
                    }
                }
            }
        } else {
            GameProgressBar(game.progressSegments, game.platform)
        }
        game.completionText?.let { CompanionMessage(it) }
    }
}

@Composable
private fun GamePlatformsAndTime(editions: List<GameLibraryEdition>, catalogPlatforms: List<String>) {
    val p = Logros.palette
    val consoles = editions.flatMap { edition ->
        consoleBadges(edition.key.platform, edition.console).ifEmpty {
            listOf(ConsoleBadge(platformLabel(edition.key.platform), null))
        }
    }
    val releasePlatforms = catalogPlatforms.flatMap { consoleBadges(editions.first().key.platform, it) }
    LibraryInfoPanel {
        CompanionPanelTitle("Plataformas")
        ConsoleBadges(releasePlatforms.ifEmpty { consoles }.distinctBy { it.icon ?: it.label.lowercase() })
        if (releasePlatforms.isEmpty()) {
            Text("En tu biblioteca", style = Logros.type.label, color = p.textMuted)
        }
    }
    LibraryInfoPanel {
        CompanionPanelTitle("Tiempo de juego")
        val measured = editions.filter { it.playtimeText != null }
        if (measured.isEmpty()) {
            CompanionMessage("Sin tiempo de juego registrado.")
        } else {
            measured.forEach { edition ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlatformTag(edition.key.platform, size = 16.dp)
                    Text(platformLabel(edition.key.platform), Modifier.weight(1f), style = Logros.type.label, color = p.textMuted)
                    Text(edition.playtimeText.orEmpty(), style = Logros.type.label, color = p.text)
                }
            }
        }
    }
}

@Composable
private fun LibraryInfoPanel(content: @Composable () -> Unit) {
    val p = Logros.palette
    Surface(
        Modifier.fillMaxWidth(), shape = TileShape, color = p.surface.copy(alpha = 0.84f),
        border = BorderStroke(1.dp, p.border.copy(alpha = 0.8f)), contentColor = p.text,
    ) {
        Column(Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) { content() }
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
