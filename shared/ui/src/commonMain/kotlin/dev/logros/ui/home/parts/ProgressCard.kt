package dev.logros.ui.home.parts

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.logros.ui.components.ProgressRing
import dev.logros.ui.design.LogrosIcons
import dev.logros.ui.design.glass
import dev.logros.ui.home.HomeKpis
import dev.logros.ui.theme.Logros

const val KPI_MEAN_LABEL = "Completado medio"
const val KPI_PLATINUM_LABEL = "Platinos / 100%"
const val KPI_COMPLETED_LABEL = "Completados"
const val KPI_UNLOCKS_LABEL = "Logros totales"

/** Por debajo de este ancho la gráfica pasa debajo de las cifras; por debajo de [RingLabelBelow], el rótulo del anillo va
 * debajo de él (640×360). */
private val StackBelow = 820.dp
private val RingLabelBelow = 600.dp

/**
 * Tarjeta de progreso: el anillo del completado medio y las otras tres cifras con su icono, separadas por líneas finas;
 * al lado (o debajo, si no cabe), en su propio vidrio, la gráfica de actividad. No es enfocable.
 */
@Composable
fun ProgressCard(kpis: HomeKpis, weekly: List<Int>, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val labelBelowRing = maxWidth < RingLabelBelow
        if (maxWidth < StackBelow) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                StatsPanel(kpis, labelBelowRing, Modifier.fillMaxWidth())
                ChartPanel(weekly, Modifier.fillMaxWidth().height(104.dp))
            }
        } else {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                StatsPanel(kpis, labelBelowRing = false, Modifier.weight(2.3f).fillMaxHeight())
                ChartPanel(weekly, Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
}

@Composable
private fun StatsPanel(kpis: HomeKpis, labelBelowRing: Boolean, modifier: Modifier) {
    val p = Logros.palette
    val t = Logros.type
    Row(
        modifier.height(IntrinsicSize.Min).glass().padding(horizontal = if (labelBelowRing) 14.dp else 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val ring = @Composable {
            Box(contentAlignment = Alignment.Center) {
                ProgressRing(
                    kpis.meanPercent,
                    size = 76.dp,
                    color = p.accentLine,
                    label = null,
                    trackColor = p.track,
                    cap = StrokeCap.Round,
                )
                Text(kpis.meanCompletion, style = t.number.copy(fontSize = 19.sp), color = p.text, maxLines = 1)
            }
        }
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
private fun ChartPanel(weekly: List<Int>, modifier: Modifier) {
    Column(modifier.glass().padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 16.dp)) {
        Text(
            ACTIVITY_CHART_DESCRIPTION,
            style = Logros.type.label,
            color = Logros.palette.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(10.dp))
        ActivityChart(weekly, Modifier.fillMaxWidth().weight(1f))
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
