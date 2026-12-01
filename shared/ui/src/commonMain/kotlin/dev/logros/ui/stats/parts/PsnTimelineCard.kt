package dev.logros.ui.stats.parts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.logros.core.metrics.PsnLevelTimeline
import dev.logros.core.model.Platform
import dev.logros.ui.components.ProgressBar
import dev.logros.ui.design.GlassPanel
import dev.logros.ui.design.PlatformTag
import dev.logros.ui.games.formatAxisDate
import dev.logros.ui.games.formatDate
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.lineOf
import kotlinx.datetime.TimeZone
import kotlin.math.roundToInt

/** Evolución histórica del nivel de trofeos de PlayStation con curva temporal e hitos recientes. */
@Composable
fun PsnTimelineCard(
    timeline: PsnLevelTimeline,
    zone: TimeZone = TimeZone.currentSystemDefault(),
    modifier: Modifier = Modifier,
) {
    val p = Logros.palette
    val psnLine = p.lineOf(Platform.PSN)
    val axisStyle = Logros.type.label.copy(fontSize = 10.sp, lineHeight = 12.sp)
    val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
    val milestones = timeline.milestones

    GlassPanel(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                PlatformTag(Platform.PSN, size = 20.dp)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Evolución de nivel PSN", style = Logros.type.title, color = p.text)
                    Text(
                        "Nivel ${timeline.currentFromAll.level} · ${timeline.currentFromAll.progressPercent.roundToInt()}% hacia el ${timeline.currentFromAll.level + 1}",
                        style = Logros.type.label,
                        color = p.textMuted,
                    )
                }
            }
            Text("Nv. ${timeline.currentFromAll.level}", style = Logros.type.title, color = psnLine)
        }

        ProgressBar(
            fraction = (timeline.currentFromAll.progressPercent / 100.0).toFloat(),
            color = psnLine,
            height = 5.dp,
            trackColor = p.track,
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
        )

        if (timeline.undatedTrophies > 0) {
            Text(
                "Nota: ${timeline.undatedTrophies} trofeos sin fecha cuentan en tu nivel total (${timeline.currentFromAll.level}), pero no se ubican en la línea temporal (nivel con fecha: ${timeline.currentFromDated.level}).",
                style = Logros.type.label,
                color = p.textMuted,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        if (milestones.size >= 2) {
            val minLvl = milestones.first().level
            val maxLvl = milestones.last().level.coerceAtLeast(minLvl + 1)
            val t0 = milestones.first().at.toEpochMilliseconds()
            val span = (milestones.last().at.toEpochMilliseconds() - t0).coerceAtLeast(1L)

            Column(Modifier.fillMaxWidth().padding(top = 12.dp).height(140.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(
                        Modifier.fillMaxHeight().width(36.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                        horizontalAlignment = Alignment.End,
                    ) {
                        Text("$maxLvl", style = axisStyle, color = p.textMuted, textAlign = TextAlign.End)
                        Text("$minLvl", style = axisStyle, color = p.textMuted, textAlign = TextAlign.End)
                    }
                    Canvas(Modifier.weight(1f).fillMaxSize()) {
                        val padX = 6.dp.toPx()
                        val padY = 6.dp.toPx()
                        val w = (size.width - 2 * padX).coerceAtLeast(1f)
                        val h = (size.height - 2 * padY).coerceAtLeast(1f)
                        drawLine(p.border.copy(alpha = 0.45f), Offset(padX, padY), Offset(padX + w, padY), 1.dp.toPx(), pathEffect = dash)
                        drawLine(p.border.copy(alpha = 0.7f), Offset(padX, padY + h), Offset(padX + w, padY + h), 1.dp.toPx())
                        drawLine(p.border.copy(alpha = 0.5f), Offset(padX, padY), Offset(padX, padY + h), 1.dp.toPx())

                        val stroke = Path()
                        val fill = Path()
                        milestones.forEachIndexed { i, m ->
                            val x = padX + ((m.at.toEpochMilliseconds() - t0).toFloat() / span) * w
                            val y = padY + (1f - ((m.level - minLvl).toFloat() / (maxLvl - minLvl)).coerceIn(0f, 1f)) * h
                            if (i == 0) {
                                stroke.moveTo(x, y)
                                fill.moveTo(x, padY + h)
                                fill.lineTo(x, y)
                            } else {
                                stroke.lineTo(x, y)
                                fill.lineTo(x, y)
                            }
                        }
                        fill.lineTo(padX + w, padY + h)
                        fill.close()
                        drawPath(
                            fill,
                            Brush.verticalGradient(listOf(psnLine.copy(alpha = 0.25f), psnLine.copy(alpha = 0.02f)), padY, padY + h),
                        )
                        drawPath(stroke, psnLine, style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                        drawCircle(psnLine, radius = 4.dp.toPx(), center = Offset(padX + w, padY))
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(start = 44.dp, end = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(formatAxisDate(milestones.first().at, zone, includeYear = true), style = axisStyle, color = p.textMuted)
                    Text(formatAxisDate(milestones.last().at, zone, includeYear = true), style = axisStyle, color = p.textMuted)
                }
            }
        }

        if (milestones.isNotEmpty()) {
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Últimos niveles alcanzados", style = Logros.type.label, color = p.textMuted)
                milestones.takeLast(5).asReversed().forEach { m ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Nv. ${m.level}",
                            style = Logros.type.label.copy(fontWeight = FontWeight.SemiBold),
                            color = psnLine,
                            modifier = Modifier.width(54.dp),
                        )
                        Text(
                            "${m.trophyName} · ${m.gameTitle}",
                            style = Logros.type.label,
                            color = p.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(formatDate(m.at, zone), style = Logros.type.label, color = p.textMuted)
                    }
                }
            }
        }
    }
}
