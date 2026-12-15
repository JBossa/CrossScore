package dev.logros.ui.secondary

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.logros.core.model.AchievementKey
import dev.logros.core.model.GameKey
import dev.logros.ui.components.ProgressBar
import dev.logros.ui.design.GlassPanel
import dev.logros.ui.design.LogrosIcons
import dev.logros.ui.design.PlatformTag
import dev.logros.ui.games.DetailUi
import dev.logros.ui.games.GameLibraryEdition
import dev.logros.ui.games.GameRowUi
import dev.logros.ui.games.GameTimeBreakdown
import dev.logros.ui.games.parts.ArtworkSource
import dev.logros.ui.games.parts.GameArtwork
import dev.logros.ui.home.ActivityRowUi
import dev.logros.ui.home.HomeUi
import dev.logros.ui.settings.Appearance
import dev.logros.ui.theme.LocalPalette
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.LogrosTheme
import dev.logros.ui.theme.PillShape
import dev.logros.ui.theme.TileShape
import dev.logros.ui.theme.paletteFor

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
    val libraryEditions: List<GameLibraryEdition> = emptyList(),
    val libraryTime: GameTimeBreakdown = GameTimeBreakdown(),
    val catalogPlatforms: List<String> = emptyList(),
    val chosenBanner: String? = null,
    val fallbackBanner: String? = null,
)

private enum class CompanionPage(val label: String) {
    OVERVIEW("Resumen"),
    ACTIVITY("Actividad"),
    SELECTION("Selección"),
}

private enum class CompanionContext { GENERAL, LIBRARY, DETAIL }

@Composable
fun CompanionScreen(content: CompanionContent) {
    LogrosTheme(content.appearance.mode, content.appearance.accent) {
        val context = when {
            content.detailKey != null -> CompanionContext.DETAIL
            content.libraryGame != null -> CompanionContext.LIBRARY
            else -> CompanionContext.GENERAL
        }
        val hasSelection = context != CompanionContext.GENERAL
        var page by rememberSaveable(context) {
            mutableStateOf(if (hasSelection) CompanionPage.SELECTION else CompanionPage.OVERVIEW)
        }
        val visiblePage = if (!hasSelection && page == CompanionPage.SELECTION) CompanionPage.OVERVIEW else page
        Column(
            Modifier.fillMaxSize().background(Logros.palette.background).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val wide = maxWidth >= 420.dp
                key(visiblePage) {
                    when (visiblePage) {
                        CompanionPage.OVERVIEW -> CompanionOverview(content.overview, wide)
                        CompanionPage.ACTIVITY -> CompanionActivity(content.overview)
                        CompanionPage.SELECTION -> key(content.detailKey ?: content.libraryGame?.key) {
                            CompanionSelection(content, wide)
                        }
                    }
                }
            }
            CompanionNavigation(visiblePage, hasSelection) { page = it }
        }
    }
}

@Composable
private fun CompanionNavigation(selected: CompanionPage, hasSelection: Boolean, onSelect: (CompanionPage) -> Unit) {
    val p = Logros.palette
    GlassPanel(Modifier.fillMaxWidth(), padding = 4.dp) {
        Row(
            Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (page in CompanionPage.entries) {
                if (page == CompanionPage.SELECTION && !hasSelection) continue
                val icon = when (page) {
                    CompanionPage.OVERVIEW -> LogrosIcons.Widgets
                    CompanionPage.ACTIVITY -> LogrosIcons.Trophy
                    CompanionPage.SELECTION -> LogrosIcons.Games
                }
                val active = selected == page
                val color = if (active) p.accentLine else p.textMuted
                Column(
                    Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).clip(TileShape)
                        .selectable(selected = active, role = Role.Tab, onClick = { onSelect(page) })
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(
                        Modifier.size(34.dp, 23.dp).clip(PillShape)
                            .background(if (active) p.accentSoft else p.surface),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
                    }
                    Text(page.label, style = Logros.type.label, color = color)
                }
            }
        }
    }
}

@Composable
private fun CompanionOverview(home: HomeUi?, wide: Boolean) {
    when {
        home == null -> CompanionNotice("Cargando resumen…")
        home.platforms.isEmpty() -> CompanionNotice("Vincula una cuenta en la pantalla principal para ver tu progreso.")
        else -> CompanionPanes(
            wide,
            primary = { OverviewMetrics(home) },
            secondary = {
                ActivityPanel(home.activity.take(4))
                WeeklyActivity(home.weeklyActivity)
            },
        )
    }
}

@Composable
private fun OverviewMetrics(home: HomeUi) {
    val p = Logros.palette
    val stage = remember(p.accent) { paletteFor(dark = true, accent = p.accent) }
    CompositionLocalProvider(LocalPalette provides stage) {
        GlassPanel(Modifier.fillMaxWidth().defaultMinSize(minHeight = 146.dp), padding = 14.dp) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Progreso medio", Modifier.weight(1f), style = Logros.type.label, color = stage.textMuted)
                Icon(LogrosIcons.Stats, contentDescription = null, tint = stage.accentLine, modifier = Modifier.size(18.dp))
            }
            Text(
                home.kpis.meanCompletion,
                style = Logros.type.number.copy(fontSize = 42.sp, lineHeight = 50.sp),
                color = stage.text,
                modifier = Modifier.padding(top = 5.dp, bottom = 10.dp),
            )
            home.kpis.meanPercent?.let {
                ProgressBar((it / 100).toFloat().coerceIn(0f, 1f), color = stage.accentLine, trackColor = stage.track, foil = true)
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MetricTile("Logros", home.kpis.totalUnlocks, LogrosIcons.Trophy, Modifier.weight(1f))
        MetricTile("Completados", home.kpis.completed, LogrosIcons.CheckCircle, Modifier.weight(1f))
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MetricTile("Platinos / 100%", home.kpis.platinumOrFull, LogrosIcons.Star, Modifier.weight(1f))
        GlassPanel(Modifier.weight(1f).defaultMinSize(minHeight = 88.dp), shape = TileShape, padding = 10.dp) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 6.dp, bottom = 8.dp),
            ) {
                home.platforms.forEach { PlatformTag(it.platform, size = 15.dp) }
            }
            Text("Plataformas", style = Logros.type.label, color = p.textMuted)
        }
    }
}

@Composable
private fun MetricTile(label: String, value: String, icon: ImageVector, modifier: Modifier) {
    val p = Logros.palette
    GlassPanel(modifier.defaultMinSize(minHeight = 88.dp), shape = TileShape, padding = 10.dp) {
        Icon(icon, contentDescription = null, tint = p.accentLine, modifier = Modifier.size(17.dp))
        Text(value, style = Logros.type.number.copy(fontSize = 22.sp, lineHeight = 27.sp), color = p.text)
        Text(label, style = Logros.type.label, color = p.textMuted)
    }
}

@Composable
private fun WeeklyActivity(counts: List<Int>) {
    if (counts.isEmpty()) return
    val p = Logros.palette
    val highest = counts.max().coerceAtLeast(1)
    GlassPanel(Modifier.fillMaxWidth(), shape = TileShape, padding = 11.dp) {
        Row(
            Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("Últimas ${counts.size} semanas", Modifier.weight(1f), style = Logros.type.label, color = p.textMuted)
            Text("${counts.last()} esta semana", style = Logros.type.label, color = p.accentLine)
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 7.dp).height(28.dp).semantics {
                contentDescription = "Logros por semana, de la más antigua a la más reciente: ${counts.joinToString()}"
            },
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            counts.forEachIndexed { index, count ->
                Box(
                    Modifier.weight(1f).height((28.dp * (count.toFloat() / highest)).coerceAtLeast(2.dp))
                        .background(
                            if (index == counts.lastIndex) p.accentLine else p.accentLine.copy(alpha = 0.35f),
                            PillShape,
                        ),
                )
            }
        }
    }
}

@Composable
private fun CompanionActivity(home: HomeUi?) {
    when {
        home == null -> CompanionNotice("Cargando actividad…")
        home.platforms.isEmpty() -> CompanionNotice("Vincula una cuenta en la pantalla principal para ver tu actividad.")
        else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            ActivityPanel(home.activity)
        }
    }
}

@Composable
private fun ActivityPanel(rows: List<ActivityRowUi>) {
    val p = Logros.palette
    GlassPanel(Modifier.fillMaxWidth(), padding = 0.dp) {
        CompanionPanelTitle("Actividad reciente", Modifier.padding(start = 13.dp, end = 13.dp, top = 11.dp, bottom = 7.dp))
        if (rows.isEmpty()) {
            CompanionMessage("Aún no hay desbloqueos recientes.", Modifier.padding(start = 13.dp, end = 13.dp, bottom = 14.dp))
        }
        rows.forEachIndexed { index, row ->
            if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 12.dp), color = p.border)
            ActivityEntry(row)
        }
    }
}

@Composable
private fun ActivityEntry(row: ActivityRowUi) {
    val p = Logros.palette
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        val art = row.iconUrl?.let { listOf(ArtworkSource(it)) }.orEmpty()
        GameArtwork(art, Modifier.size(32.dp).clip(PillShape)) {
            Box(Modifier.fillMaxSize().background(p.surfaceRaised), contentAlignment = Alignment.Center) {
                Icon(LogrosIcons.Trophy, null, tint = p.textMuted, modifier = Modifier.size(16.dp))
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(row.name, style = Logros.type.body, color = p.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    row.gameAndPlatform, Modifier.weight(1f), style = Logros.type.label, color = p.textMuted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(row.agoText, style = Logros.type.label.copy(fontSize = 10.sp), color = p.textMuted, maxLines = 1)
            }
        }
    }
}

@Composable
internal fun CompanionPanes(
    wide: Boolean,
    primary: @Composable ColumnScope.() -> Unit,
    secondary: @Composable ColumnScope.() -> Unit,
) {
    val gap = Arrangement.spacedBy(10.dp)
    if (wide) {
        Row(Modifier.fillMaxSize(), horizontalArrangement = gap) {
            Column(Modifier.weight(0.9f).fillMaxHeight().verticalScroll(rememberScrollState()), gap, content = primary)
            Column(Modifier.weight(1.1f).fillMaxHeight().verticalScroll(rememberScrollState()), gap, content = secondary)
        }
    } else {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), gap) {
            primary()
            secondary()
        }
    }
}

@Composable
internal fun CompanionPanelTitle(title: String, modifier: Modifier = Modifier) {
    Text(title, modifier.semantics { heading() }, style = Logros.type.title, color = Logros.palette.text)
}

@Composable
internal fun CompanionNotice(message: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        GlassPanel(padding = 16.dp) { CompanionMessage(message) }
    }
}

@Composable
internal fun CompanionMessage(message: String, modifier: Modifier = Modifier) {
    if (message.isNotBlank()) Text(message, modifier, style = Logros.type.body, color = Logros.palette.textMuted)
}
