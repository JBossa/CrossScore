package dev.logros.ui.secondary

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.logros.core.metrics.formatDurationEs
import dev.logros.core.model.AchievementKey
import dev.logros.core.model.Platform
import dev.logros.core.model.Tier
import dev.logros.ui.components.ProgressBar
import dev.logros.ui.components.ProgressRing
import dev.logros.ui.design.GlassPanel
import dev.logros.ui.design.HoloBrush
import dev.logros.ui.design.HoloMid
import dev.logros.ui.design.PlatformTag
import dev.logros.ui.design.TrophyTierIcon
import dev.logros.ui.games.AchievementRowUi
import dev.logros.ui.games.CompletionKind
import dev.logros.ui.games.DetailHeader
import dev.logros.ui.games.DetailUi
import dev.logros.ui.games.GameLibraryEdition
import dev.logros.ui.games.GameRowUi
import dev.logros.ui.games.GameTimeBreakdown
import dev.logros.ui.games.activeSpanForDisplay
import dev.logros.ui.games.completionLabel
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
import dev.logros.ui.theme.LogrosPalette
import dev.logros.ui.theme.LogrosType
import dev.logros.ui.theme.PanelShape
import dev.logros.ui.theme.PillShape
import dev.logros.ui.theme.TileShape
import dev.logros.ui.theme.lineOf
import dev.logros.ui.theme.paletteFor

private const val PlatformPreviewCount = 3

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
                val hasGroups = game.hasProgressGroups()
                val timeRows = timeBreakdownRows(game.platform, content.libraryTime)
                val showCompletionInProgress = content.libraryTime.primaryCompletion == null
                val platformsUnderProgress = timeRows.isNotEmpty() && (!hasGroups || (game.progressSegments.size <= 2 && timeRows.size >= 3))
                if (wide && platformsUnderProgress) {
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.Top) {
                        GamePlaytime(editions, timeRows, Modifier.weight(1.05f))
                        Column(Modifier.weight(0.95f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            GameProgress(game, showCompletionInProgress)
                            GamePlatforms(editions, content.catalogPlatforms)
                        }
                    }
                } else if (wide && hasGroups) {
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.Top) {
                        Column(Modifier.weight(0.98f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            GamePlaytime(editions, timeRows)
                            GamePlatforms(editions, content.catalogPlatforms)
                        }
                        GameProgress(game, showCompletionInProgress, Modifier.weight(1.02f))
                    }
                } else if (wide) {
                    Row(
                        Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                    ) {
                        GamePlaytime(editions, timeRows, Modifier.weight(1f).fillMaxHeight())
                        GameProgress(game, showCompletionInProgress, Modifier.weight(1f).fillMaxHeight())
                    }
                    GamePlatforms(editions, content.catalogPlatforms)
                } else {
                    GamePlaytime(editions, timeRows)
                    GameProgress(game, showCompletionInProgress)
                    GamePlatforms(editions, content.catalogPlatforms)
                }
            }
        }
    }
}

private fun GameRowUi.hasProgressGroups(): Boolean =
    progressSegments.size > 1 || progressSegments.any { !it.isBase }

@Composable
private fun GameProgress(game: GameRowUi, showCompletionText: Boolean, modifier: Modifier = Modifier) {
    val p = Logros.palette
    LibraryInfoPanel(modifier) {
        CompanionPanelTitle("Progreso")
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(percentLabel(game.percent), style = Logros.type.number, color = p.accentLine)
            CompanionMessage(game.progressText)
        }
        if (game.hasProgressGroups()) {
            HorizontalDivider(color = p.border)
            game.progressSegments.forEach { subset ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ProgressRing(
                        subset.progress.percent, size = 27.dp, label = null,
                        color = p.lineOf(game.platform),
                        brush = HoloBrush.takeIf { subset.completed },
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
            GameProgressBar(game.progressSegments, game.platform, Modifier.padding(top = 4.dp))
        }
        if (showCompletionText) game.completionText?.let { CompanionMessage(it) }
    }
}

@Composable
private fun GamePlatforms(editions: List<GameLibraryEdition>, catalogPlatforms: List<String>) {
    val p = Logros.palette
    val consoles = editions.flatMap { edition ->
        consoleBadges(edition.key.platform, edition.console).ifEmpty {
            listOf(ConsoleBadge(platformLabel(edition.key.platform), null))
        }
    }
    val ownedKeys = consoles.mapTo(mutableSetOf()) { it.icon ?: it.label.lowercase() }
    val releasePlatforms = catalogPlatforms.flatMap { consoleBadges(editions.first().key.platform, it) }
    val platforms = releasePlatforms.ifEmpty { consoles }
        .distinctBy { it.icon ?: it.label.lowercase() }
        .let { all ->
            if (releasePlatforms.isEmpty()) all
            else all.partition { (it.icon ?: it.label.lowercase()) in ownedKeys }.let { (owned, rest) -> owned + rest }
        }
    val remaining = platforms.size - PlatformPreviewCount
    var expanded by rememberSaveable { mutableStateOf(false) }
    LibraryInfoPanel {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CompanionPanelTitle("Plataformas", Modifier.weight(1f))
            if (remaining > 0) {
                CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                    Surface(
                        onClick = { expanded = !expanded },
                        shape = PillShape,
                        color = p.accentSoft,
                        contentColor = p.accentLine,
                    ) {
                        Text(
                            if (expanded) "Ver menos" else "Ver $remaining más",
                            style = Logros.type.label,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
        ConsoleBadges(if (expanded) platforms else platforms.take(PlatformPreviewCount))
        if (releasePlatforms.isEmpty()) Text("En tu biblioteca", style = Logros.type.label, color = p.textMuted)
    }
}

private data class TimeMetricRow(
    val label: String,
    val value: String,
    val platinum: Boolean = false,
    val emphasize: Boolean = false,
)

private fun timeBreakdownRows(platform: Platform, time: GameTimeBreakdown): List<TimeMetricRow> = buildList {
    listOfNotNull(time.primaryCompletion, time.secondaryCompletion).forEach { completion ->
        val platinum = completion.kind == CompletionKind.PLATINUM
        add(
            TimeMetricRow(
                label = completionLabel(completion.kind),
                value = formatDurationEs(completion.doneAt - completion.firstAt),
                platinum = platinum,
                emphasize = true,
            ),
        )
    }
    activeSpanForDisplay(time.activeSpanText, time.primaryCompletion)?.let {
        add(TimeMetricRow("Periodo activo", it))
    }
    time.paceText?.let { add(TimeMetricRow("Ritmo medio", it)) }
    time.lastPlayedText?.let { add(TimeMetricRow("Última partida", it)) }
    time.firstUnlockText?.let {
        add(TimeMetricRow(if (platform == Platform.PSN) "Primer trofeo" else "Primer logro", it))
    }
    val lastUnlock = time.lastUnlockText?.takeIf { it != time.firstUnlockText && it != time.lastPlayedText }
    if (lastUnlock != null) {
        val label = if (time.primaryCompletion?.kind == CompletionKind.ALL) "Completado el" else "Último desbloqueo"
        add(TimeMetricRow(label, lastUnlock))
    }
}

@Composable
private fun TimeBreakdownList(rows: List<TimeMetricRow>, highlightEmphasized: Boolean = false) {
    val p = Logros.palette
    val type = Logros.type
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        rows.forEach { row ->
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (row.platinum) TrophyTierIcon(Tier.PLATINUM, size = 14.dp)
                Text(
                    row.label, Modifier.weight(1f),
                    style = type.label, color = p.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    row.value,
                    style = if (row.emphasize) type.label.copy(fontWeight = FontWeight.SemiBold) else type.label,
                    color = if (highlightEmphasized && row.emphasize) p.accentLine else p.text,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun GamePlaytime(
    editions: List<GameLibraryEdition>,
    timeRows: List<TimeMetricRow>,
    modifier: Modifier = Modifier,
) {
    val p = Logros.palette
    val type = Logros.type
    val measured = editions.filter { it.playtimeText != null }
    val first = measured.firstOrNull()
    val repeatedPlatform = measured.groupingBy { it.key.platform }.eachCount().values.any { it > 1 }
    LibraryInfoPanel(modifier) {
        CompanionPanelTitle("Tiempo de juego")
        if (first == null && timeRows.isEmpty()) {
            CompanionMessage("Sin datos de tiempo registrados.")
        } else {
            if (first != null) {
                Text(playtimeHeadline(first.playtimeText.orEmpty(), p, type), style = type.number)
                CompanionPlatform(
                    first.key.platform,
                    if (repeatedPlatform) first.console?.takeIf(String::isNotBlank) else null,
                )
                if (measured.size > 1 && timeRows.isEmpty()) HorizontalDivider(color = p.border)
                measured.drop(1).forEach { edition ->
                    val label = if (repeatedPlatform) {
                        edition.console?.takeIf(String::isNotBlank) ?: platformLabel(edition.key.platform)
                    } else platformLabel(edition.key.platform)
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PlatformTag(edition.key.platform, size = 16.dp)
                        Text(label, Modifier.weight(1f), style = type.label, color = p.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(edition.playtimeText.orEmpty(), style = type.label, color = p.text)
                    }
                }
            }
            if (timeRows.isNotEmpty()) {
                if (first != null) HorizontalDivider(color = p.border)
                TimeBreakdownList(timeRows, highlightEmphasized = first == null)
            }
        }
    }
}

private fun playtimeHeadline(text: String, p: LogrosPalette, type: LogrosType): AnnotatedString {
    val suffix = listOf(" jugados", " jugadas").firstOrNull { text.endsWith(it) }
    return buildAnnotatedString {
        if (suffix == null) {
            withStyle(SpanStyle(color = p.accentLine, fontSize = type.number.fontSize, fontWeight = type.number.fontWeight)) {
                append(text)
            }
        } else {
            withStyle(SpanStyle(color = p.accentLine, fontSize = type.number.fontSize, fontWeight = type.number.fontWeight)) {
                append(text.removeSuffix(suffix))
            }
            withStyle(SpanStyle(color = p.textMuted, fontSize = type.body.fontSize, fontWeight = FontWeight.Normal)) {
                append(suffix)
            }
        }
    }
}

@Composable
private fun LibraryInfoPanel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val p = Logros.palette
    Surface(
        modifier.fillMaxWidth(), shape = TileShape, color = p.surface.copy(alpha = 0.84f),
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
    val completed = group?.completed ?: ((percent ?: 0.0) >= 100.0)
    val line = if (completed) HoloMid else p.lineOf(header.platform)
    DetailBanner(header)
    GlassPanel(Modifier.fillMaxWidth(), padding = 13.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(group?.title ?: "Progreso", style = Logros.type.label, color = p.textMuted)
            Text(percentLabel(percent), style = Logros.type.number, color = line)
            ProgressBar(
                ((percent ?: 0.0) / 100).toFloat().coerceIn(0f, 1f), color = line, trackColor = p.track,
                brush = HoloBrush.takeIf { completed },
            )
            CompanionMessage(
                if (group == null) "${header.total.earned}/${header.total.total}"
                else groupProgressLabel(group, header.platform),
            )
        }
    }
    val breakdown = detail.toTimeBreakdown()
    val rows = buildList {
        header.playtimeText?.let { add(TimeMetricRow("Tiempo jugado", it, emphasize = true)) }
        addAll(timeBreakdownRows(header.platform, breakdown))
    }
    if (rows.isNotEmpty()) {
        GlassPanel(Modifier.fillMaxWidth(), padding = 13.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("Tiempo de juego", style = Logros.type.label, color = p.textMuted)
                TimeBreakdownList(rows)
            }
        }
    }
}

private fun DetailUi.toTimeBreakdown(): GameTimeBreakdown = GameTimeBreakdown(
    primaryCompletion = header.completion,
    secondaryCompletion = header.secondaryCompletion,
    activeSpanText = activeSpanForDisplay(metrics.activeSpanText, header.completion),
    paceText = metrics.paceText,
    firstUnlockText = header.firstUnlockText,
    lastUnlockText = metrics.lastUnlockText,
    lastPlayedText = header.lastPlayedText,
)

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
private fun CompanionPlatform(platform: Platform, detail: String? = null) {
    val label = detail?.takeIf(String::isNotBlank)?.let { "${platformLabel(platform)} · $it" } ?: platformLabel(platform)
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        PlatformTag(platform, size = 17.dp)
        Text(label, style = Logros.type.label, color = Logros.palette.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
