package dev.logros.ui.home.parts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.logros.ui.components.ProgressRing
import dev.logros.ui.design.LogrosIcons
import dev.logros.ui.design.focusGlow
import dev.logros.ui.design.glass
import dev.logros.ui.games.formatThousands
import dev.logros.ui.home.HomeActivityDay
import dev.logros.ui.home.HomeKpis
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PillShape
import kotlinx.datetime.number
import kotlin.math.roundToInt

const val KPI_MEAN_LABEL = "Completado medio"
const val KPI_PLATINUM_LABEL = "Platinos / 100%"
const val KPI_COMPLETED_LABEL = "Completados"
const val KPI_UNLOCKS_LABEL = "Logros totales"

/** Por debajo de este ancho la gráfica pasa debajo de las cifras; por debajo de [RingLabelBelow], el rótulo del anillo va
 * debajo de él (640×360). */
private val StackBelow = 720.dp
private val RingLabelBelow = 600.dp

/**
 * Tarjeta de progreso: el anillo del completado medio y las otras tres cifras con su icono, separadas por líneas finas;
 * al lado (o debajo, si no cabe), en su propio vidrio, la gráfica de actividad. No es enfocable.
 */
@Composable
fun ProgressCard(
    kpis: HomeKpis,
    weekly: List<Int>,
    modifier: Modifier = Modifier,
    onOpenStats: (() -> Unit)? = null,
    daily: List<HomeActivityDay> = emptyList(),
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val labelBelowRing = maxWidth < RingLabelBelow
        val compact = maxWidth < 400.dp
        if (maxWidth < StackBelow) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                StatsPanel(kpis, labelBelowRing, compact, Modifier.fillMaxWidth())
                ChartPanel(weekly, daily, Modifier.fillMaxWidth().height(156.dp), onOpenStats)
            }
        } else {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                StatsPanel(kpis, labelBelowRing = false, compact = false, Modifier.weight(2.15f).fillMaxHeight())
                ChartPanel(weekly, daily, Modifier.weight(1.15f).fillMaxHeight().heightIn(min = 142.dp), onOpenStats)
            }
        }
    }
}

@Composable
private fun StatsPanel(kpis: HomeKpis, labelBelowRing: Boolean, compact: Boolean, modifier: Modifier) {
    val p = Logros.palette
    val t = Logros.type
    val ring = @Composable {
        Box(contentAlignment = Alignment.Center) {
            ProgressRing(
                kpis.meanPercent,
                size = if (compact) 54.dp else 76.dp,
                color = p.accentLine,
                label = null,
                trackColor = p.track,
                cap = StrokeCap.Round,
                foil = true,
            )
            Text(kpis.meanCompletion, style = t.number.copy(fontSize = if (compact) 15.sp else 19.sp), color = p.text, maxLines = 1)
        }
    }
    if (compact) {
        Column(modifier.glass().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    ring()
                    Text(KPI_MEAN_LABEL, style = t.label, color = p.text, modifier = Modifier.padding(top = 6.dp))
                }
                Stat(LogrosIcons.Trophy, kpis.platinumOrFull, KPI_PLATINUM_LABEL, Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                Stat(LogrosIcons.CheckCircle, kpis.completed, KPI_COMPLETED_LABEL, Modifier.weight(1f))
                Stat(LogrosIcons.Layers, kpis.totalUnlocks, KPI_UNLOCKS_LABEL, Modifier.weight(1f))
            }
        }
        return
    }
    Row(
        modifier.height(IntrinsicSize.Min).glass().padding(horizontal = if (labelBelowRing) 14.dp else 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (labelBelowRing) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                ring()
                Spacer(Modifier.height(6.dp))
                Text(KPI_MEAN_LABEL, style = t.label, color = p.text, maxLines = 1)
            }
            Spacer(Modifier.width(6.dp))
        } else {
            ring()
            Spacer(Modifier.width(14.dp))
            Text(KPI_MEAN_LABEL, style = t.title, color = p.text, maxLines = 2, modifier = Modifier.widthIn(max = 116.dp))
            Spacer(Modifier.width(10.dp))
        }
        Stat(LogrosIcons.Trophy, kpis.platinumOrFull, KPI_PLATINUM_LABEL, Modifier.weight(1f))
        Stat(LogrosIcons.CheckCircle, kpis.completed, KPI_COMPLETED_LABEL, Modifier.weight(1f))
        Stat(LogrosIcons.Layers, kpis.totalUnlocks, KPI_UNLOCKS_LABEL, Modifier.weight(1f))
    }
}

@Composable
private fun ChartPanel(
    weekly: List<Int>,
    daily: List<HomeActivityDay>,
    modifier: Modifier,
    onOpenStats: (() -> Unit)?,
) {
    val p = Logros.palette
    var dailySelected by rememberSaveable { mutableStateOf(false) }
    val showDays = dailySelected && daily.isNotEmpty()
    val counts = if (showDays) daily.map { it.unlocks } else weekly
    val title = if (showDays) "Actividad (${daily.size} días)" else ACTIVITY_CHART_DESCRIPTION
    val periodLabel: (Int) -> String = if (showDays) {
        { i -> daily[i].date.let { "${it.day}/${it.month.number}/${it.year}" } }
    } else {
        { i -> weeklyBarLabel(i, counts.size) }
    }
    var selectedPeriod by remember(showDays, daily.lastOrNull()?.date) { mutableStateOf<Int?>(null) }
    val total = counts.sum()
    val avgTenths = if (counts.isEmpty()) 0 else ((total * 10.0) / counts.size).roundToInt()
    val avgLabel = if (avgTenths % 10 == 0) "${avgTenths / 10}" else "${avgTenths / 10},${avgTenths % 10}"
    val selected = selectedPeriod?.takeIf { it in counts.indices }
    val metricText = if (selected != null) {
        val count = counts[selected]
        val plural = if (count == 1) "1 logro" else "${formatThousands(count)} logros"
        "$plural · ${periodLabel(selected)}"
    } else {
        "${formatThousands(total)} logros · $avgLabel/${if (showDays) "día" else "sem"}"
    }

    Column(modifier.glass().padding(start = 14.dp, end = 12.dp, top = 8.dp, bottom = 8.dp)) {
        val headerMod = if (onOpenStats != null) {
            Modifier
                .focusProperties { canFocus = false }
                .heightIn(min = 48.dp)
                .clickable(
                    interactionSource = null, indication = null, role = Role.Button,
                    onClickLabel = "Ver estadísticas", onClick = onOpenStats,
                )
        } else {
            Modifier.heightIn(min = 40.dp)
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).then(headerMod), verticalArrangement = Arrangement.Center) {
                Text(title, style = Logros.type.label, color = p.textMuted)
                Text(metricText, style = Logros.type.label.copy(fontSize = 11.sp), color = if (selected != null) p.accentLine else p.text)
            }
            if (daily.isNotEmpty()) {
                val label = if (showDays) "Mostrar 12 semanas" else "Mostrar 7 días"
                Box(
                    Modifier.heightIn(min = 48.dp)
                        .focusGlow(PillShape, grow = false)
                        .clip(PillShape)
                        .clickable(interactionSource = null, indication = null, role = Role.Button) { dailySelected = !showDays }
                        .semantics { contentDescription = label }
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(if (showDays) "12 sem." else "7 días", style = Logros.type.label, color = p.accentLine)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        ActivityChart(
            weekly = counts,
            modifier = Modifier.fillMaxWidth().weight(1f),
            selectedIndex = selected,
            onSelect = { idx -> selectedPeriod = if (selectedPeriod == idx) null else idx },
            description = title,
            periodLabel = periodLabel,
            axisLabels = if (showDays) {
                listOf(periodLabel(0).substringBeforeLast('/'), periodLabel(counts.size / 2).substringBeforeLast('/'), "Hoy")
            } else {
                listOf("-${counts.lastIndex}s", "-${counts.size / 2}s", "Actual")
            },
        )
    }
}

/** Una cifra con su icono encima y su rótulo debajo, con una línea fina a la izquierda. */
@Composable
private fun Stat(icon: ImageVector, value: String, label: String, modifier: Modifier) {
    val p = Logros.palette
    val t = Logros.type
    Row(modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(1.dp).fillMaxHeight(0.7f).background(p.border))
        // Poco relleno: justo por encima de [StackBelow] (la Thor, con el margen del Inicio) «Platinos / 100%» aún cabe.
        Column(Modifier.weight(1f).padding(horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, contentDescription = null, tint = p.accentLine, modifier = Modifier.size(24.dp))
            Spacer(Modifier.height(6.dp))
            Text(value, style = t.number.copy(fontSize = 22.sp), color = p.text, maxLines = 1)
            Text(
                label,
                style = t.label.copy(fontWeight = FontWeight.Normal),
                color = p.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
