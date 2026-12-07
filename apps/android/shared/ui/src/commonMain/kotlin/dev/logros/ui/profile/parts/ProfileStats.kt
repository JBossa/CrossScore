package dev.logros.ui.profile.parts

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
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.logros.core.model.Tier
import dev.logros.ui.design.TrophyTierIcon
import dev.logros.ui.design.glass
import dev.logros.ui.design.trophyTierLabel
import dev.logros.ui.games.formatThousands
import dev.logros.ui.profile.ProfileUi
import dev.logros.ui.profile.StatUi
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PanelShape
import dev.logros.ui.theme.PillShape
import dev.logros.ui.theme.TileShape
import dev.logros.ui.theme.lineOf
import dev.logros.ui.theme.paletteFor

const val PROFILE_STATS_TAG = "profile-stats"
const val PROFILE_TROPHIES_TAG = "profile-trophies"
const val PROFILE_STAT_CARD_TAG = "profile-stat"

private val StatsGap = 12.dp
private val TwoColumnBelow = 640.dp

/**
 * Métricas del perfil en tarjetas de vidrio con acento de la plataforma; en PSN añade el desglose de trofeos por tipo.
 */
@Composable
fun ProfileStats(
    profile: ProfileUi,
    trophiesTitle: String,
    modifier: Modifier = Modifier,
) {
    val p = Logros.palette
    val platformLine = p.lineOf(profile.platform)
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val narrow = maxWidth < TwoColumnBelow
        Column(verticalArrangement = Arrangement.spacedBy(StatsGap)) {
            val cols = if (narrow && profile.stats.size > 2) 2 else profile.stats.size.coerceAtLeast(1)
            profile.stats.chunked(cols).forEach { row ->
                Row(
                    Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(StatsGap),
                ) {
                    row.forEach { stat ->
                        StatTile(stat, platformLine, Modifier.weight(1f).fillMaxHeight())
                    }
                    repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            if (profile is ProfileUi.Psn) {
                TrophiesPanel(trophiesTitle, profile.trophies, narrow, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun StatTile(stat: StatUi, accent: Color, modifier: Modifier) {
    val p = Logros.palette
    val t = Logros.type
    Row(
        modifier
            .testTag(PROFILE_STAT_CARD_TAG)
            .glass(TileShape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(3.dp).height(34.dp).background(accent, PillShape))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                stat.value,
                style = t.number.copy(fontSize = 22.sp),
                color = p.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                stat.label,
                style = t.label.copy(fontWeight = FontWeight.Normal),
                color = p.textMuted,
            )
        }
    }
}

@Composable
private fun TrophiesPanel(title: String, trophies: Map<Tier, Int>, narrow: Boolean, modifier: Modifier) {
    val p = Logros.palette
    val t = Logros.type
    // Los colores de los trofeos (platino, oro, plata, bronce) son claros: van en pastillas oscuras para mantener
    // contraste alto también en modo claro.
    val darkChip = remember(p.accent) { paletteFor(dark = true, accent = p.accent) }
    val tiers = listOf(
        Tier.PLATINUM to darkChip.platinum,
        Tier.GOLD to darkChip.gold,
        Tier.SILVER to darkChip.silver,
        Tier.BRONZE to darkChip.bronze,
    ).mapNotNull { (tier, color) -> trophies[tier]?.let { Triple(tier, it, color) } }

    Column(
        modifier
            .testTag(PROFILE_TROPHIES_TAG)
            .glass(PanelShape)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, style = t.title.copy(fontSize = 15.sp), color = p.text, maxLines = 1)
        if (tiers.isEmpty()) {
            Text("—", style = t.label, color = p.textMuted)
        } else {
            val columns = if (narrow) 2 else 4
            tiers.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { (tier, count, color) ->
                        TrophyChip(tier, count, color, darkChip.surfaceRaised, Modifier.weight(1f))
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun TrophyChip(tier: Tier, count: Int, color: Color, background: Color, modifier: Modifier) {
    val label = trophyTierLabel(tier)
    val value = formatThousands(count)
    Row(
        modifier
            .background(background, PillShape)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .semantics(mergeDescendants = true) { contentDescription = "$label: $count" },
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrophyTierIcon(tier, size = 18.dp, tint = color)
        Column {
            Text(value, style = Logros.type.body, color = color)
            Text(label, style = Logros.type.label, color = color)
        }
    }
}
