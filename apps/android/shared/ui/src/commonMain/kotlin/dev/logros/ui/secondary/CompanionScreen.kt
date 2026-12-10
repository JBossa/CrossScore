package dev.logros.ui.secondary

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.logros.core.model.AchievementKey
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.ui.design.GlassPanel
import dev.logros.ui.design.LogrosIcons
import dev.logros.ui.design.PlatformTag
import dev.logros.ui.games.DetailUi
import dev.logros.ui.games.GameRowUi
import dev.logros.ui.games.parts.AchievementBadge
import dev.logros.ui.games.parts.ArtworkSource
import dev.logros.ui.games.parts.GameArtwork
import dev.logros.ui.games.parts.GameProgressBar
import dev.logros.ui.games.parts.groupProgressLabel
import dev.logros.ui.home.HomeUi
import dev.logros.ui.settings.Appearance
import dev.logros.ui.sync.percentLabel
import dev.logros.ui.sync.platformLabel
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.LogrosTheme
import dev.logros.ui.theme.TileShape

data class CompanionSettings(
    val enabled: Boolean,
    val available: Boolean,
    val showing: Boolean,
    val onEnabledChange: (Boolean) -> Unit,
)

data class CompanionContent(
    val appearance: Appearance = Appearance(),
    val overview: HomeUi? = null,
    val libraryGame: GameRowUi? = null,
    val detailKey: GameKey? = null,
    val detail: DetailUi? = null,
    val selectedAchievement: AchievementKey? = null,
)

@Composable
fun CompanionScreen(content: CompanionContent) {
    LogrosTheme(content.appearance.mode, content.appearance.accent) {
        key(content.detailKey ?: content.libraryGame?.key) {
            Column(
                Modifier.fillMaxSize().background(Logros.palette.background)
                    .verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                when {
                    content.detailKey != null -> {
                        val detail = content.detail
                        if (detail == null) CompanionMessage("Cargando juego…")
                        else CompanionDetail(detail, content.selectedAchievement)
                    }
                    content.libraryGame != null -> CompanionGame(content.libraryGame)
                    else -> CompanionOverview(content.overview)
                }
            }
        }
    }
}

@Composable
private fun CompanionOverview(home: HomeUi?) {
    val p = Logros.palette
    Text("Actividad reciente", style = Logros.type.display, color = p.text)
    when {
        home == null -> CompanionMessage("Cargando actividad…")
        home.platforms.isEmpty() -> GlassPanel(Modifier.fillMaxWidth()) {
            CompanionMessage("Vincula una cuenta en la pantalla principal para ver tus logros aquí.")
        }
        else -> {
            GlassPanel(Modifier.fillMaxWidth(), padding = 12.dp) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CompanionStat(home.kpis.totalUnlocks, "Logros", Modifier.weight(1f))
                    CompanionStat(home.kpis.completed, "Completados", Modifier.weight(1f))
                    CompanionStat(home.kpis.meanCompletion, "Progreso medio", Modifier.weight(1f))
                }
            }
            GlassPanel(Modifier.fillMaxWidth(), padding = 0.dp) {
                if (home.activity.isEmpty()) {
                    CompanionMessage("Aún no hay desbloqueos recientes.", Modifier.padding(14.dp))
                }
                home.activity.forEachIndexed { index, row ->
                    if (index > 0) HorizontalDivider(color = p.border)
                    ListItem(
                        headlineContent = { Text(row.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { CompanionMessage(row.gameAndPlatform) },
                        leadingContent = {
                            val art = row.iconUrl?.let { listOf(ArtworkSource(it)) }.orEmpty()
                            GameArtwork(art, Modifier.size(34.dp).clip(TileShape)) {
                                Box(Modifier.fillMaxSize().background(p.surfaceRaised), contentAlignment = Alignment.Center) {
                                    Icon(LogrosIcons.Trophy, null, tint = p.textMuted, modifier = Modifier.size(18.dp))
                                }
                            }
                        },
                        trailingContent = { Text(row.agoText, style = Logros.type.label, color = p.textMuted) },
                        colors = ListItemDefaults.colors(containerColor = p.surface),
                    )
                }
            }
        }
    }
}

@Composable
private fun CompanionStat(value: String, label: String, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(value, style = Logros.type.number, color = Logros.palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, style = Logros.type.label, color = Logros.palette.textMuted)
    }
}

@Composable
private fun CompanionGame(game: GameRowUi) {
    val p = Logros.palette
    Text("Juego seleccionado", style = Logros.type.title, color = p.textMuted)
    GlassPanel(Modifier.fillMaxWidth(), padding = 14.dp) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            val sources = listOfNotNull(
                game.coverArtUrl?.let { ArtworkSource(it) },
                game.coverUrl?.let { ArtworkSource(it, fit = true) },
                game.igdbCoverUrl?.let { ArtworkSource(it) },
            ).distinctBy { it.url }
            GameArtwork(sources, Modifier.size(84.dp, 126.dp).clip(TileShape)) {
                Box(Modifier.fillMaxSize().background(p.surfaceRaised), contentAlignment = Alignment.Center) {
                    Icon(LogrosIcons.Games, null, tint = p.textMuted, modifier = Modifier.size(30.dp))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                CompanionTitle(game.title, game.platform)
                CompanionMessage("${game.progressText} · ${percentLabel(game.percent)}")
                GameProgressBar(game.progressSegments, game.platform)
                game.playtimeText?.let { CompanionMessage(it) }
                game.completionText?.let { CompanionMessage(it) }
            }
        }
    }
}

@Composable
private fun CompanionDetail(detail: DetailUi, selected: AchievementKey?) {
    val p = Logros.palette
    val header = detail.header
    val group = detail.tabs.getOrNull(detail.selectedTab)
    CompanionTitle(header.title, header.platform)
    val percent = group?.progress?.percent ?: header.percent
    GlassPanel(Modifier.fillMaxWidth(), padding = 14.dp) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                group?.title ?: "Progreso", Modifier.weight(1f), style = Logros.type.title, color = p.text,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(percentLabel(percent), style = Logros.type.title, color = if (group?.completed == true) p.success else p.accentLine)
        }
        LinearProgressIndicator(
            progress = { ((percent ?: 0.0) / 100).toFloat().coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            color = if (group?.completed == true) p.success else p.accentLine,
            trackColor = p.track,
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
        CompanionMessage(if (group == null) "${header.total.earned}/${header.total.total}" else groupProgressLabel(group, header.platform))
    }

    val row = detail.rows.firstOrNull { it.key == selected } ?: detail.rows.firstOrNull()
    if (row != null) {
        Text("Logro seleccionado", style = Logros.type.label, color = p.textMuted)
        GlassPanel(Modifier.fillMaxWidth(), padding = 14.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                AchievementBadge(row, 52.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(row.name, style = Logros.type.title, color = p.text)
                    CompanionMessage(if (row.masked) "Puedes revelar este logro desde la pantalla principal." else row.description)
                }
            }
            val facts = listOfNotNull(
                row.timeText ?: "Pendiente".takeUnless { row.earned },
                "Hardcore".takeIf { row.hardcore },
                row.rarityText.takeIf { row.rarityPercent != null },
                row.pointsText,
            ).joinToString(" · ")
            if (facts.isNotEmpty()) {
                HorizontalDivider(Modifier.padding(vertical = 10.dp), color = p.border)
                CompanionMessage(facts)
            }
        }
    } else {
        CompanionMessage(
            if (detail.hasDetail) "No hay logros visibles en este grupo."
            else "Aún no hay logros sincronizados para este juego.",
        )
    }
}

@Composable
private fun CompanionTitle(title: String, platform: Platform) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            PlatformTag(platform, size = 18.dp)
            Text(platformLabel(platform), style = Logros.type.label, color = Logros.palette.textMuted)
        }
        Text(title, style = Logros.type.display, color = Logros.palette.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun CompanionMessage(message: String, modifier: Modifier = Modifier) {
    if (message.isNotBlank()) Text(message, modifier, style = Logros.type.body, color = Logros.palette.textMuted)
}
