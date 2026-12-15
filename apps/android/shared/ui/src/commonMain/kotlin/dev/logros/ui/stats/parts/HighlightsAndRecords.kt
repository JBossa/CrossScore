package dev.logros.ui.stats.parts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.logros.core.metrics.PlatformSpecificBreakdown
import dev.logros.core.metrics.RareUnlockHighlight
import dev.logros.core.metrics.StatsHighlights
import dev.logros.core.metrics.formatDurationEs
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.RaAwardKind
import dev.logros.core.model.Tier
import dev.logros.ui.components.ProgressRing
import dev.logros.ui.design.DataChip
import dev.logros.ui.design.GlassPanel
import dev.logros.ui.design.LogrosIcons
import dev.logros.ui.design.PlatformTag
import dev.logros.ui.design.TrophyTierIcon
import dev.logros.ui.design.focusGlow
import dev.logros.ui.design.trophyTierColor
import dev.logros.ui.design.trophyTierLabel
import dev.logros.ui.games.formatThousands
import dev.logros.ui.games.rarityLabel
import dev.logros.ui.sync.percentLabel
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PillShape
import dev.logros.ui.theme.TileShape

/** Panel principal de KPIs: anillo de completado medio y métricas clave (juegos, platinos, completados, logros, racha). [global]: de todas las plataformas. */
@Composable
fun StatsHighlightsCard(
    highlights: StatsHighlights,
    modifier: Modifier = Modifier,
    global: Boolean = true,
) {
    val p = Logros.palette
    val mean = highlights.meanCompletion
    GlassPanel(modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val compact = maxWidth < 760.dp
            val ring = @Composable {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        ProgressRing(
                            percent = mean ?: 0.0,
                            size = 82.dp,
                            color = p.accentLine,
                            label = null,
                            trackColor = p.track,
                            cap = StrokeCap.Round,
                            foil = global,
                        )
                        Text(
                            percentLabel(mean),
                            style = Logros.type.number.copy(fontSize = 19.sp),
                            color = p.text,
                            maxLines = 1,
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Completado medio", style = Logros.type.title, color = p.text)
                        Text(
                            "${formatThousands(highlights.startedGames)} de ${formatThousands(highlights.totalGames)} iniciados",
                            style = Logros.type.label,
                            color = p.textMuted,
                        )
                    }
                }
            }
            val kpis = listOf(
                "Platinos / Base 100%" to formatThousands(highlights.platinumOrFullGames),
                "Completados (100%)" to formatThousands(highlights.completedGames),
                "Logros totales" to formatThousands(highlights.totalUnlocks),
                "Racha máxima" to if (highlights.longestStreakDays == 1) "1 día" else "${highlights.longestStreakDays} días",
            )
            if (compact) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    ring()
                    kpis.chunked(2).forEach { pair ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            pair.forEach { (label, value) ->
                                KpiTile(label, value, Modifier.weight(1f))
                            }
                        }
                    }
                }
            } else {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ring()
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        kpis.forEach { (label, value) ->
                            KpiTile(label, value, Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KpiTile(label: String, value: String, modifier: Modifier = Modifier) {
    val p = Logros.palette
    Column(
        modifier
            .background(p.surfaceRaised.copy(alpha = 0.65f), TileShape)
            .border(1.dp, p.border, TileShape)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(value, style = Logros.type.number.copy(fontSize = 20.sp), color = p.text, maxLines = 1)
        Text(label, style = Logros.type.label, color = p.textMuted)
    }
}

/** Récords de velocidad de completado y Top 5 logros más raros conseguidos. */
@Composable
fun RecordsCard(
    highlights: StatsHighlights,
    onOpenGame: (GameKey) -> Unit,
    onOpenAchievement: (RareUnlockHighlight, FocusRequester) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = Logros.palette
    val hasSpeed = highlights.fastestCompletion != null || highlights.slowestCompletion != null
    val hasRarest = highlights.rarestUnlocks.isNotEmpty()
    GlassPanel(modifier.fillMaxWidth()) {
        Text("Récords y logros más raros", style = Logros.type.title, color = p.text)
        if (!hasSpeed && !hasRarest) {
            Text(
                "Aún no hay récords suficientes para mostrar.",
                style = Logros.type.body,
                color = p.textMuted,
                modifier = Modifier.padding(top = 10.dp),
            )
            return@GlassPanel
        }
        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            highlights.fastestCompletion?.let { fast ->
                RecordRow(
                    badge = "Completado más rápido",
                    title = fast.title,
                    detail = formatDurationEs(fast.duration),
                    platform = fast.game.platform,
                    imageUrl = fast.coverUrl,
                    fallbackIcon = LogrosIcons.Games,
                    onClick = { onOpenGame(fast.game) },
                )
            }
            highlights.slowestCompletion?.takeIf { it.game != highlights.fastestCompletion?.game }?.let { slow ->
                RecordRow(
                    badge = "Completado más largo",
                    title = slow.title,
                    detail = formatDurationEs(slow.duration),
                    platform = slow.game.platform,
                    imageUrl = slow.coverUrl,
                    fallbackIcon = LogrosIcons.Games,
                    onClick = { onOpenGame(slow.game) },
                )
            }
            if (hasRarest) {
                Text(
                    "Top logros más raros",
                    style = Logros.type.label,
                    color = p.textMuted,
                    modifier = Modifier.padding(top = 4.dp),
                )
                highlights.rarestUnlocks.forEach { rare ->
                    key(rare.key) {
                        val foco = remember { FocusRequester() }
                        RecordRow(
                            badge = rarityLabel(rare.rarityPercent),
                            title = rare.achievementName,
                            detail = rare.gameTitle,
                            platform = rare.key.game.platform,
                            imageUrl = rare.iconUrl,
                            fallbackIcon = LogrosIcons.Trophy,
                            modifier = Modifier.focusRequester(foco),
                            onClick = { onOpenAchievement(rare, foco) },
                        )
                    }
                }
            }
        }
    }
}

private val RecordThumbShape = RoundedCornerShape(8.dp)

@Composable
private fun RecordRow(
    badge: String,
    title: String,
    detail: String,
    platform: Platform,
    imageUrl: String?,
    fallbackIcon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val p = Logros.palette
    var imageFailed by remember(imageUrl) { mutableStateOf(false) }
    Row(
        modifier
            .fillMaxWidth()
            .focusGlow(TileShape, grow = false)
            .clip(TileShape)
            .background(p.surfaceRaised.copy(alpha = 0.55f), TileShape)
            .border(1.dp, p.border, TileShape)
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(42.dp)
                .clip(RecordThumbShape)
                .background(p.track)
                .border(1.dp, p.border, RecordThumbShape),
            contentAlignment = Alignment.Center,
        ) {
            if (imageUrl != null && !imageFailed) {
                AsyncImage(
                    model = imageUrl,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    onError = { imageFailed = true },
                )
            } else {
                Icon(fallbackIcon, contentDescription = null, tint = p.accentLine, modifier = Modifier.size(20.dp))
            }
        }
        PlatformTag(platform, size = 20.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title,
                style = Logros.type.body.copy(fontWeight = FontWeight.SemiBold),
                color = p.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(detail, style = Logros.type.label, color = p.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(badge, style = Logros.type.label, color = p.accentLine, maxLines = 1)
        Icon(LogrosIcons.ChevronRight, contentDescription = null, tint = p.textMuted, modifier = Modifier.size(16.dp))
    }
}

/** Desglose nativo por plataforma: trofeos/puntos PSN, Hardcore/Softcore/Premios RA, Gamerscore Xbox. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlatformBreakdownCard(
    filter: Platform?,
    breakdown: PlatformSpecificBreakdown,
    raBeatenGames: Int,
    modifier: Modifier = Modifier,
) {
    val p = Logros.palette
    val showPsn = (filter == null || filter == Platform.PSN) && breakdown.psnTrophies.isNotEmpty()
    val showRa = (filter == null || filter == Platform.RETROACHIEVEMENTS) &&
        (breakdown.raHardcoreUnlocks > 0 || breakdown.raSoftcoreOnlyUnlocks > 0 || breakdown.raAwards.isNotEmpty() || raBeatenGames > 0)
    val showXbox = (filter == null || filter == Platform.XBOX) && breakdown.xboxGamerscoreEarned > 0L
    if (!showPsn && !showRa && !showXbox) return

    GlassPanel(modifier.fillMaxWidth()) {
        Text("Desglose específico por plataforma", style = Logros.type.title, color = p.text)
        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (showPsn) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        PlatformTag(Platform.PSN, size = 18.dp)
                        Text("PlayStation", style = Logros.type.body.copy(fontWeight = FontWeight.SemiBold), color = p.text)
                        Text("· ${formatLongThousands(breakdown.psnPoints)} pts", style = Logros.type.label, color = p.textMuted)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(Tier.PLATINUM, Tier.GOLD, Tier.SILVER, Tier.BRONZE).forEach { tier ->
                            val count = breakdown.psnTrophies[tier] ?: 0
                            if (count > 0) {
                                val color = trophyTierColor(tier, p)
                                Row(
                                    Modifier.background(p.track, PillShape).padding(horizontal = 10.dp, vertical = 5.dp),
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    TrophyTierIcon(tier, size = 14.dp, tint = color)
                                    Text("${trophyTierLabel(tier)}: ${formatThousands(count)}", style = Logros.type.label, color = p.text)
                                }
                            }
                        }
                    }
                }
            }
            if (showRa) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        PlatformTag(Platform.RETROACHIEVEMENTS, size = 18.dp)
                        Text("RetroAchievements", style = Logros.type.body.copy(fontWeight = FontWeight.SemiBold), color = p.text)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        DataChip("Hardcore", "${formatThousands(breakdown.raHardcoreUnlocks)} (${formatLongThousands(breakdown.raHardcorePoints)} pts)")
                        if (breakdown.raSoftcoreOnlyUnlocks > 0) {
                            DataChip("Softcore", "${formatThousands(breakdown.raSoftcoreOnlyUnlocks)} (${formatLongThousands(breakdown.raSoftcorePoints)} pts)")
                        }
                        val mastered = breakdown.raAwards[RaAwardKind.MASTERED] ?: 0
                        val completed = breakdown.raAwards[RaAwardKind.COMPLETED] ?: 0
                        if (mastered > 0) DataChip("Masterizados", formatThousands(mastered))
                        if (completed > 0) DataChip("Completados", formatThousands(completed))
                        if (raBeatenGames > 0) DataChip("Beaten", formatThousands(raBeatenGames))
                    }
                }
            }
            if (showXbox) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        PlatformTag(Platform.XBOX, size = 18.dp)
                        Text("Xbox", style = Logros.type.body.copy(fontWeight = FontWeight.SemiBold), color = p.text)
                    }
                    DataChip("Gamerscore acumulado", "${formatLongThousands(breakdown.xboxGamerscoreEarned)} G")
                }
            }
        }
    }
}
