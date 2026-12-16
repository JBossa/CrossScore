package dev.logros.ui.stats.parts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.logros.core.metrics.PsnLevelMilestone
import dev.logros.core.metrics.PsnLevelTimeline
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.ui.components.ProgressBar
import dev.logros.ui.components.formatTimestampAxisLabels
import dev.logros.ui.components.isSubTwoDayWindow
import dev.logros.ui.design.GlassPanel
import dev.logros.ui.design.PlatformTag
import dev.logros.ui.design.bringIntoViewWithHalo
import dev.logros.ui.design.focusGlow
import dev.logros.ui.games.formatAxisDate
import dev.logros.ui.games.formatDate
import dev.logros.ui.games.formatThousands
import dev.logros.ui.games.formatUnlockTime
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.TileShape
import kotlinx.datetime.TimeZone
import kotlin.math.roundToInt
import kotlin.time.Instant

internal const val PSN_CHART_TAG = "stats-psn-chart"

/** Evolución histórica del nivel de trofeos de PlayStation con curva temporal e hitos recientes. */
@Composable
fun PsnTimelineCard(
    timeline: PsnLevelTimeline,
    zone: TimeZone = TimeZone.currentSystemDefault(),
    modifier: Modifier = Modifier,
    onOpenGame: ((GameKey) -> Unit)? = null,
    milestoneModifier: (PsnLevelMilestone) -> Modifier = { Modifier },
) {
    val p = Logros.palette
    val psnLine = statsPlatformColor(Platform.PSN, p)
    val milestones = timeline.milestones
    val level = timeline.currentFromAll.level
    val maxLevel = level >= 999
    val progress = if (maxLevel) 100.0 else timeline.currentFromAll.progressPercent.coerceIn(0.0, 100.0)
    val target = if (maxLevel) "Nivel máximo" else "Hacia el nivel ${level + 1}"

    GlassPanel(modifier.fillMaxWidth()) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PlatformTag(Platform.PSN, size = 24.dp)
            Text("Evolución de nivel PSN", style = Logros.type.title, color = p.text)
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Nivel ${formatThousands(level)}", style = Logros.type.title, color = psnLine, modifier = Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.End) {
                Text("${progress.roundToInt()}%", style = Logros.type.body, color = p.text)
                Text(target, style = Logros.type.label, color = p.textMuted)
            }
        }
        ProgressBar(
            fraction = (progress / 100.0).toFloat(),
            color = psnLine,
            height = 5.dp,
            trackColor = p.track,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )

        if (timeline.undatedTrophies > 0) {
            val count = timeline.undatedTrophies
            val note = if (count == 1) {
                "Un trofeo sin fecha cuenta para el nivel actual y queda fuera del gráfico."
            } else {
                "${formatThousands(count)} trofeos sin fecha cuentan para el nivel actual y quedan fuera del gráfico."
            }
            val datedLevel = timeline.currentFromDated.level
            val datedNote = if (datedLevel != level) " Nivel calculado con fechas: ${formatThousands(datedLevel)}." else ""
            Text(note + datedNote, style = Logros.type.label, color = p.textMuted, modifier = Modifier.padding(top = 8.dp))
        }

        if (milestones.size >= 2) {
            val points = remember(milestones, zone) {
                milestones.map {
                    TrendPoint(
                        it.at.toEpochMilliseconds(), it.level, formatAxisDate(it.at, zone, includeYear = true),
                        "${formatDate(it.at, zone)} · Nivel ${formatThousands(it.level)}",
                    )
                }
            }
            InteractiveTrendChart(
                points,
                "Evolución de nivel PSN por fecha",
                psnLine,
                modifier = Modifier.padding(top = 12.dp).testTag(PSN_CHART_TAG),
                minimum = points.first().value,
                axisLabelsFor = { times, vp ->
                    formatTimestampAxisLabels(times, vp, zone, forceIncludeYear = true, showMid = true)
                },
                detailFor = { pt, showTime ->
                    val instant = Instant.fromEpochMilliseconds(pt.time)
                    val date = if (showTime) formatUnlockTime(instant, zone) else formatDate(instant, zone)
                    "$date · Nivel ${formatThousands(pt.value)}"
                },
                isSubTwoDay = ::isSubTwoDayWindow,
            )
        } else {
            Text(
                "Aún faltan niveles con fecha para mostrar la evolución.",
                style = Logros.type.label, color = p.textMuted, modifier = Modifier.padding(top = 12.dp),
            )
        }

        if (milestones.isNotEmpty()) {
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Últimos niveles alcanzados", style = Logros.type.label, color = p.textMuted)
                milestones.takeLast(5).asReversed().forEach { milestone ->
                    val open = if (onOpenGame == null) Modifier else Modifier.bringIntoViewWithHalo()
                        .focusGlow(TileShape, grow = false)
                        .clickable(
                            interactionSource = null, indication = null, role = Role.Button, onClickLabel = "Abrir juego",
                        ) { onOpenGame(milestone.trophyKey.game) }
                    Row(
                        Modifier.fillMaxWidth().then(milestoneModifier(milestone)).then(open)
                            .heightIn(min = 48.dp).padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Nv. ${milestone.level}", style = Logros.type.label.copy(fontWeight = FontWeight.SemiBold), color = psnLine)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(milestone.trophyName, style = Logros.type.body, color = p.text)
                            Text(
                                "${milestone.gameTitle} · ${formatDate(milestone.at, zone)}",
                                style = Logros.type.label, color = p.textMuted,
                            )
                        }
                    }
                }
            }
        }
    }
}
