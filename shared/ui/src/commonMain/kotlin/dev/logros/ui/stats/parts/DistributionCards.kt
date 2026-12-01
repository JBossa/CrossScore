package dev.logros.ui.stats.parts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.logros.core.metrics.CompletionBucket
import dev.logros.core.metrics.DistributionSlice
import dev.logros.core.metrics.Rank
import dev.logros.core.metrics.RarityBreakdown
import dev.logros.core.model.Platform
import dev.logros.ui.components.ProgressBar
import dev.logros.ui.design.GlassPanel
import dev.logros.ui.design.PlatformTag
import dev.logros.ui.games.formatThousands
import dev.logros.ui.games.rarityName
import dev.logros.ui.sync.platformLabel
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.lineOf
import kotlin.math.roundToInt

/** Distribución de desbloqueos por banda de rareza (conservando aparte los desbloqueos sin dato de rareza). */
@Composable
fun RarityDistributionCard(
    rarity: RarityBreakdown,
    modifier: Modifier = Modifier,
) {
    val p = Logros.palette
    GlassPanel(modifier.fillMaxWidth()) {
        Text("Distribución por rareza", style = Logros.type.title, color = p.text)
        if (rarity.slices.isEmpty() && rarity.unknownCount == 0) {
            Text(
                "Sin desbloqueos registrados.",
                style = Logros.type.body,
                color = p.textMuted,
                modifier = Modifier.padding(top = 10.dp),
            )
            return@GlassPanel
        }
        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            rarity.slices.forEach { slice ->
                DistributionRow(
                    label = rarityName(slice.key),
                    count = slice.count,
                    fraction = slice.fraction.toFloat(),
                    color = rarityColor(slice.key, p),
                )
            }
            if (rarity.unknownCount > 0) {
                Text(
                    "Sin dato de rareza: ${formatThousands(rarity.unknownCount)}",
                    style = Logros.type.label,
                    color = p.textMuted,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

/** Distribución de rangos S–F de la biblioteca. */
@Composable
fun RanksDistributionCard(
    ranks: List<DistributionSlice<Rank>>,
    modifier: Modifier = Modifier,
) {
    val p = Logros.palette
    GlassPanel(modifier.fillMaxWidth()) {
        Text("Rangos de juegos (S–F)", style = Logros.type.title, color = p.text)
        if (ranks.isEmpty()) {
            Text("Sin juegos con logros medibles.", style = Logros.type.body, color = p.textMuted, modifier = Modifier.padding(top = 10.dp))
            return@GlassPanel
        }
        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ranks.forEach { slice ->
                DistributionRow(
                    label = "Rango ${slice.key.name}",
                    count = slice.count,
                    fraction = slice.fraction.toFloat(),
                    color = rankColor(slice.key, p),
                )
            }
        }
    }
}

/** Distribución de porcentaje de completado por franjas (0%..100%). */
@Composable
fun CompletionBucketsCard(
    buckets: List<DistributionSlice<CompletionBucket>>,
    modifier: Modifier = Modifier,
) {
    val p = Logros.palette
    GlassPanel(modifier.fillMaxWidth()) {
        Text("Distribución de completado", style = Logros.type.title, color = p.text)
        if (buckets.isEmpty()) {
            Text("Sin juegos con logros medibles.", style = Logros.type.body, color = p.textMuted, modifier = Modifier.padding(top = 10.dp))
            return@GlassPanel
        }
        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            buckets.forEach { slice ->
                val color = when (slice.key) {
                    CompletionBucket.COMPLETE -> p.gold
                    CompletionBucket.NEAR_FULL -> p.accentLine
                    CompletionBucket.MID_HIGH -> p.platinum
                    CompletionBucket.MID_LOW -> p.success
                    CompletionBucket.LOW -> p.silver
                    CompletionBucket.ZERO -> p.textMuted
                }
                DistributionRow(
                    label = completionBucketLabel(slice.key),
                    count = slice.count,
                    fraction = slice.fraction.toFloat(),
                    color = color,
                )
            }
        }
    }
}

/** Juegos por plataforma (en vista General) o por subplataforma/consola (al filtrar por plataforma). */
@Composable
fun CategoryDistributionCard(
    title: String,
    slices: List<DistributionSlice<String>>,
    isPlatformKeys: Boolean,
    modifier: Modifier = Modifier,
) {
    val p = Logros.palette
    GlassPanel(modifier.fillMaxWidth()) {
        Text(title, style = Logros.type.title, color = p.text)
        if (slices.isEmpty()) {
            Text("Sin juegos registrados.", style = Logros.type.body, color = p.textMuted, modifier = Modifier.padding(top = 10.dp))
            return@GlassPanel
        }
        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            slices.take(10).forEach { slice ->
                val platform = if (isPlatformKeys) Platform.entries.firstOrNull { it.name == slice.key } else null
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (platform != null) {
                        Row(
                            Modifier.width(126.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PlatformTag(platform, size = 18.dp)
                            Text(
                                platformLabel(platform),
                                style = Logros.type.label,
                                color = p.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else {
                        Text(
                            slice.key,
                            style = Logros.type.label,
                            color = p.text,
                            modifier = Modifier.width(126.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    ProgressBar(
                        fraction = slice.fraction.toFloat(),
                        color = platform?.let { p.lineOf(it) } ?: p.accentLine,
                        height = 7.dp,
                        trackColor = p.track,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "${formatThousands(slice.count)} (${(slice.fraction * 100.0).roundToInt()}%)",
                        style = Logros.type.label,
                        color = p.textMuted,
                        textAlign = TextAlign.End,
                        modifier = Modifier.width(74.dp),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** Desbloqueos repartidos por plataforma (visible en vista General cuando hay varias plataformas). */
@Composable
fun PlatformUnlocksCard(
    slices: List<DistributionSlice<Platform>>,
    modifier: Modifier = Modifier,
) {
    val p = Logros.palette
    GlassPanel(modifier.fillMaxWidth()) {
        Text("Logros por plataforma", style = Logros.type.title, color = p.text)
        if (slices.isEmpty()) {
            Text("Sin desbloqueos registrados.", style = Logros.type.body, color = p.textMuted, modifier = Modifier.padding(top = 10.dp))
            return@GlassPanel
        }
        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            slices.forEach { slice ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        Modifier.width(126.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PlatformTag(slice.key, size = 18.dp)
                        Text(
                            platformLabel(slice.key),
                            style = Logros.type.label,
                            color = p.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    ProgressBar(
                        fraction = slice.fraction.toFloat(),
                        color = p.lineOf(slice.key),
                        height = 7.dp,
                        trackColor = p.track,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "${formatThousands(slice.count)} (${(slice.fraction * 100.0).roundToInt()}%)",
                        style = Logros.type.label,
                        color = p.textMuted,
                        textAlign = TextAlign.End,
                        modifier = Modifier.width(82.dp),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun DistributionRow(
    label: String,
    count: Int,
    fraction: Float,
    color: Color,
) {
    val p = Logros.palette
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = Logros.type.label.copy(fontWeight = FontWeight.Medium),
            color = p.text,
            modifier = Modifier.width(92.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        ProgressBar(
            fraction = fraction,
            color = color,
            height = 7.dp,
            trackColor = p.track,
            modifier = Modifier.weight(1f),
        )
        Text(
            "${formatThousands(count)} (${(fraction * 100f).roundToInt()}%)",
            style = Logros.type.label,
            color = p.textMuted,
            textAlign = TextAlign.End,
            modifier = Modifier.width(78.dp),
            maxLines = 1,
        )
    }
}
