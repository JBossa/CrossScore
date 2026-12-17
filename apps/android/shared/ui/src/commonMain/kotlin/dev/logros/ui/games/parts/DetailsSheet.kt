package dev.logros.ui.games.parts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.logros.core.metrics.Rarity
import dev.logros.ui.components.ProgressBar
import dev.logros.ui.design.BottomSheet
import dev.logros.ui.design.DataChip
import dev.logros.ui.design.TrophyTierIcon
import dev.logros.ui.design.trophyTierColor
import dev.logros.ui.design.trophyTierLabel
import dev.logros.ui.games.AchievementRowUi
import dev.logros.ui.games.ChartPoint
import dev.logros.ui.games.DetailHeader
import dev.logros.ui.games.GameMetricsSummary
import dev.logros.ui.games.ProgressChart
import dev.logros.ui.games.RarityCount
import dev.logros.ui.games.TierCount
import dev.logros.ui.games.rarityName
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.TileShape
import kotlinx.datetime.TimeZone

const val DETAIL_SHEET_TAG = "detail-sheet"

/**
 * Hoja «Métricas» del juego: hitos de fecha, ritmo, gráfica con ejes X/Y, logro más raro ganado,
 * distribución por rareza y desglose por tipo de trofeo (PSN).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailsSheet(
    header: DetailHeader,
    chart: List<ChartPoint>,
    onDismiss: () -> Unit,
    visible: Boolean,
    metrics: GameMetricsSummary = GameMetricsSummary(),
    rarestEarned: AchievementRowUi? = null,
    zone: TimeZone = TimeZone.currentSystemDefault(),
) {
    val p = Logros.palette
    BottomSheet(
        visible = visible,
        onDismiss = onDismiss,
        title = "Métricas",
        modifier = Modifier.testTag(DETAIL_SHEET_TAG),
    ) {
        val hasChips = header.firstUnlockText != null ||
            header.milestone != null ||
            metrics.paceText != null ||
            metrics.activeSpanText != null
        if (hasChips) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                header.firstUnlockText?.let { DataChip("Primer logro", it) }
                header.milestone?.let { DataChip(it.label, it.dateText) }
                metrics.paceText?.let { DataChip("Ritmo medio", it) }
                metrics.activeSpanText?.let { DataChip("Periodo activo", it) }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Avance en el tiempo", style = Logros.type.label, color = p.textMuted)
                if (chart.isNotEmpty()) {
                    val axisHint = if (metrics.undatedUnlocks > 0) {
                        "Eje Y: logros · Eje X: fecha y hora (${metrics.undatedUnlocks} sin fecha)"
                    } else {
                        "Eje Y: logros · Eje X: fecha y hora"
                    }
                    Text(axisHint, style = Logros.type.label, color = p.textMuted)
                }
            }
            if (chart.isEmpty()) {
                Text("Sin logros con fecha", style = Logros.type.body, color = p.textMuted)
            } else {
                val description = if (chart.size == 1) "1 logro con fecha" else "${chart.size} logros con fecha"
                ProgressChart(
                    points = chart,
                    maxY = metrics.chartMaxY.takeIf { it > 1 } ?: metrics.totalAchievements.takeIf { it > 0 },
                    startLabel = metrics.chartStartLabel,
                    midLabel = metrics.chartMidLabel,
                    endLabel = metrics.chartEndLabel,
                    zone = zone,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(164.dp)
                        .testTag("detail-chart")
                        .semantics { contentDescription = description },
                )
            }
        }

        if (rarestEarned != null) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(p.surface, TileShape)
                    .border(1.dp, p.border, TileShape)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("Logro más raro obtenido", style = Logros.type.label, color = p.textMuted)
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        rarestEarned.name,
                        style = Logros.type.body.copy(fontWeight = FontWeight.SemiBold),
                        color = p.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(rarestEarned.rarityText, style = Logros.type.label, color = p.accentLine)
                }
            }
        }

        if (metrics.rarityBreakdown.isNotEmpty() || metrics.unknownRarityTotal > 0) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Desglose por rareza", style = Logros.type.label, color = p.textMuted)
                metrics.rarityBreakdown.forEach { item ->
                    RarityProgressRow(item)
                }
                if (metrics.unknownRarityTotal > 0) {
                    Text(
                        "Sin dato de rareza: ${metrics.unknownRarityEarned}/${metrics.unknownRarityTotal}",
                        style = Logros.type.label,
                        color = p.textMuted,
                    )
                }
            }
        }

        if (metrics.tierBreakdown.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Trofeos por categoría", style = Logros.type.label, color = p.textMuted)
                metrics.tierBreakdown.forEach { item ->
                    TierProgressRow(item)
                }
            }
        }
    }
}

@Composable
private fun RarityProgressRow(item: RarityCount) {
    val p = Logros.palette
    val color = when (item.rarity) {
        Rarity.ULTRA_RARE -> p.gold
        Rarity.VERY_RARE -> p.accentLine
        Rarity.RARE -> p.platinum
        Rarity.UNCOMMON -> p.success
        Rarity.COMMON -> p.textMuted
    }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            rarityName(item.rarity),
            style = Logros.type.label,
            color = p.text,
            modifier = Modifier.width(88.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        ProgressBar(
            fraction = if (item.total > 0) item.earned.toFloat() / item.total else 0f,
            color = color,
            height = 6.dp,
            trackColor = p.track,
            modifier = Modifier.weight(1f),
        )
        Text(
            "${item.earned}/${item.total}",
            style = Logros.type.label,
            color = p.textMuted,
            modifier = Modifier.width(48.dp),
        )
    }
}

@Composable
private fun TierProgressRow(item: TierCount) {
    val p = Logros.palette
    val color = trophyTierColor(item.tier, p)
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.width(88.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TrophyTierIcon(item.tier, size = 14.dp, tint = color)
            Text(trophyTierLabel(item.tier), style = Logros.type.label, color = p.text)
        }
        ProgressBar(
            fraction = if (item.total > 0) item.earned.toFloat() / item.total else 0f,
            color = color,
            height = 6.dp,
            trackColor = p.track,
            modifier = Modifier.weight(1f),
        )
        Text(
            "${item.earned}/${item.total}",
            style = Logros.type.label,
            color = p.textMuted,
            modifier = Modifier.width(48.dp),
        )
    }
}
