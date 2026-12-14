package dev.logros.ui.games.parts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.logros.core.metrics.formatDurationEs
import dev.logros.core.model.Platform
import dev.logros.core.model.RaAwardKind
import dev.logros.core.model.Tier
import dev.logros.ui.components.ProgressBar
import dev.logros.ui.components.ProgressRing
import dev.logros.ui.design.DataChip
import dev.logros.ui.design.GlassPanel
import dev.logros.ui.design.HoloBrush
import dev.logros.ui.design.HoloMid
import dev.logros.ui.design.TrophyTierIcon
import dev.logros.ui.design.focusGlow
import dev.logros.ui.games.CompletionKind
import dev.logros.ui.games.DetailTab
import dev.logros.ui.games.DetailUi
import dev.logros.ui.games.activeSpanForDisplay
import dev.logros.ui.games.completionLabel
import dev.logros.ui.sync.awardLabel
import dev.logros.ui.sync.percentLabel
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PanelShape
import dev.logros.ui.theme.lineOf

internal fun groupProgressLabel(group: DetailTab, platform: Platform): String {
    val unit = when (platform) {
        Platform.PSN -> if (group.progress.total == 1) "trofeo" else "trofeos"
        else -> if (group.progress.total == 1) "logro" else "logros"
    }
    val status = when {
        group.raAward?.kind == RaAwardKind.MASTERED || group.raAward?.kind == RaAwardKind.COMPLETED ->
            awardLabel(group.raAward.kind)
        group.completed -> "Completado"
        group.remaining == 1 -> "Falta 1"
        group.remaining > 1 -> "Faltan ${group.remaining}"
        else -> null
    }
    return listOfNotNull("${group.progress.earned}/${group.progress.total} $unit", status).joinToString(" · ")
}

@Composable
internal fun ActiveGroupProgress(group: DetailTab, platform: Platform) {
    val palette = Logros.palette
    val color = if (group.completed) HoloMid else palette.lineOf(platform)
    Column(Modifier.fillMaxWidth().padding(top = 5.dp, bottom = 3.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                groupProgressLabel(group, platform), Modifier.weight(1f), style = Logros.type.label,
                color = palette.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(percentLabel(group.progress.percent), style = Logros.type.label, color = color)
        }
        ProgressBar(
            (group.progress.percent?.div(100) ?: 0.0).toFloat(), color = color, height = 4.dp,
            brush = HoloBrush.takeIf { group.completed },
        )
    }
}

@Composable
internal fun DetailGroupBreakdown(detail: DetailUi, onGroup: (Int) -> Unit) {
    if (detail.tabs.size < 2) return
    val platform = detail.header.platform
    val completed = detail.tabs.count { it.completed }
    val title = if (platform == Platform.RETROACHIEVEMENTS) "Progreso por subset" else "Progreso por grupo"
    Text(title, style = Logros.type.title, color = Logros.palette.text)
    Text("$completed de ${detail.tabs.size} completados", style = Logros.type.label, color = Logros.palette.textMuted)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = 10.dp
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalArrangement = Arrangement.spacedBy(gap),
            maxItemsInEachRow = if (maxWidth >= 560.dp) 2 else 1,
        ) {
            detail.tabs.forEachIndexed { index, tab ->
                GlassPanel(
                    Modifier.weight(1f).focusGlow(PanelShape, grow = false)
                        .clickable(role = Role.Button) { onGroup(index) },
                    padding = 10.dp,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        ProgressRing(
                            tab.progress.percent, size = 42.dp,
                            color = Logros.palette.lineOf(platform),
                            brush = HoloBrush.takeIf { tab.completed },
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(tab.title, style = Logros.type.body, color = Logros.palette.text)
                            Text(groupProgressLabel(tab, platform), style = Logros.type.label, color = Logros.palette.textMuted)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun GameTimeSection(detail: DetailUi) {
    val header = detail.header
    val metrics = detail.metrics
    val activeSpan = activeSpanForDisplay(metrics.activeSpanText, header.completion)
    if (header.playtimeText == null && header.lastPlayedText == null && header.completion == null &&
        activeSpan == null && metrics.paceText == null
    ) return
    Text("Tiempo de juego", style = Logros.type.title, color = Logros.palette.text)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        header.playtimeText?.let { DataChip("Tiempo jugado", it) }
        listOfNotNull(header.completion, header.secondaryCompletion).forEach { completion ->
            val platinum = completion.kind == CompletionKind.PLATINUM
            DataChip(
                if (platinum) "Tiempo al platino" else completionLabel(completion.kind),
                formatDurationEs(completion.doneAt - completion.firstAt),
                leading = if (platinum) ({ TrophyTierIcon(Tier.PLATINUM) }) else null,
            )
        }
        activeSpan?.let { DataChip("Periodo activo", it) }
        metrics.paceText?.let { DataChip("Ritmo medio", it) }
        header.lastPlayedText?.let { DataChip("Última partida", it) }
    }
}
