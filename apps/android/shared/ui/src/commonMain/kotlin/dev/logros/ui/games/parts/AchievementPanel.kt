package dev.logros.ui.games.parts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.logros.core.model.Tier
import dev.logros.ui.components.ProgressBar
import dev.logros.ui.design.Pill
import dev.logros.ui.design.PillEmphasis
import dev.logros.ui.design.TrophyTierIcon
import dev.logros.ui.design.focusGlow
import dev.logros.ui.design.glass
import dev.logros.ui.design.trophyTierColor
import dev.logros.ui.design.trophyTierLabel
import dev.logros.ui.games.AchievementRowUi
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PillShape

const val DETAIL_PANEL_TAG = "detail-panel"
const val DETAIL_REVEAL_BUTTON_TAG = "detail-reveal-btn"
const val DETAIL_HIDE_BUTTON_TAG = "detail-hide-btn"

/**
 * Panel del logro enfocado: lateral de vidrio en pantallas anchas, o franja inferior compacta (≥ 68 dp) en pantallas
 * estrechas. Nunca expone el nombre ni la descripción real mientras [AchievementRowUi.masked] sea true.
 */
@Composable
fun AchievementPanel(
    row: AchievementRowUi,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    onReveal: () -> Unit = {},
) {
    if (compact) {
        CompactAchievementPanel(row, modifier, onReveal)
    } else {
        FullAchievementPanel(row, modifier, onReveal)
    }
}

@Composable
private fun FullAchievementPanel(
    row: AchievementRowUi,
    modifier: Modifier,
    onReveal: () -> Unit,
) {
    val p = Logros.palette
    BoxWithConstraints(modifier.testTag(DETAIL_PANEL_TAG).glass()) {
        val tight = maxHeight < 290.dp
        val iconSize = if (tight) 60.dp else 96.dp
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(if (tight) 12.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(if (tight) 6.dp else 10.dp),
        ) {
            AchievementBadge(row, size = iconSize)
            if (row.masked) {
                Text("Logro oculto", style = Logros.type.title, color = p.text)
                if (!tight) {
                    Text(
                        "Contenido oculto para evitar spoilers.",
                        style = Logros.type.body,
                        color = p.textMuted,
                    )
                }
                Pill(
                    "Revelar logro",
                    Modifier
                        .testTag(DETAIL_REVEAL_BUTTON_TAG)
                        .focusGlow(PillShape, grow = false)
                        .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onReveal),
                    emphasis = PillEmphasis.ACCENT,
                )
            } else {
                Text(
                    row.name,
                    style = Logros.type.title,
                    color = p.text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (row.description.isNotBlank()) {
                    Text(
                        row.description,
                        style = Logros.type.body,
                        color = p.textMuted,
                        maxLines = if (tight) 2 else 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BadgesRow(row)
                row.timeText?.let {
                    Text(it, style = Logros.type.label, color = p.textMuted)
                }
                RarityBlock(row)
                if (row.hidden && !row.earned) {
                    Pill(
                        "Ocultar logro",
                        Modifier
                            .testTag(DETAIL_HIDE_BUTTON_TAG)
                            .focusGlow(PillShape, grow = false)
                            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onReveal),
                        emphasis = PillEmphasis.GLASS,
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactAchievementPanel(
    row: AchievementRowUi,
    modifier: Modifier,
    onReveal: () -> Unit,
) {
    val p = Logros.palette
    Row(
        modifier
            .testTag(DETAIL_PANEL_TAG)
            .glass()
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AchievementBadge(row, size = 44.dp)
        if (row.masked) {
            Text(
                "Logro oculto",
                style = Logros.type.body.copy(fontWeight = FontWeight.SemiBold),
                color = p.text,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Pill(
                "Revelar logro",
                Modifier
                    .testTag(DETAIL_REVEAL_BUTTON_TAG)
                    .focusGlow(PillShape, grow = false)
                    .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onReveal),
                emphasis = PillEmphasis.ACCENT,
            )
        } else {
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        row.name,
                        style = Logros.type.body.copy(fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 16.sp),
                        color = p.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    CompactBadges(row)
                }
                if (row.description.isNotBlank()) {
                    Text(
                        row.description,
                        style = Logros.type.label.copy(fontWeight = FontWeight.Normal, fontSize = 11.sp, lineHeight = 14.sp),
                        color = p.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    row.timeText?.let {
                        Text(
                            it,
                            style = Logros.type.label.copy(fontWeight = FontWeight.Normal, fontSize = 11.sp, lineHeight = 14.sp),
                            color = p.textMuted,
                            maxLines = 1,
                        )
                    }
                    Text(
                        row.rarityText,
                        style = Logros.type.label.copy(fontSize = 11.sp, lineHeight = 14.sp),
                        color = p.accentLine,
                        maxLines = 1,
                    )
                }
            }
            if (row.hidden && !row.earned) {
                Pill(
                    "Ocultar",
                    Modifier
                        .testTag(DETAIL_HIDE_BUTTON_TAG)
                        .focusGlow(PillShape, grow = false)
                        .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onReveal),
                    emphasis = PillEmphasis.GLASS,
                )
            }
        }
    }
}

@Composable
private fun BadgesRow(row: AchievementRowUi) {
    val p = Logros.palette
    val hasAny = row.tier != null || row.pointsText != null || row.hardcore
    if (!hasAny) return
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        row.tier?.let { tier ->
            val color = trophyTierColor(tier, p)
            Row(
                Modifier.background(p.track, PillShape).padding(horizontal = 10.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TrophyTierIcon(tier, size = 14.dp, tint = color)
                Text(trophyTierLabel(tier), style = Logros.type.label, color = color)
            }
        }
        row.pointsText?.let { Pill(it, emphasis = PillEmphasis.MUTED) }
        if (row.hardcore) {
            Text(
                "Hardcore",
                style = Logros.type.label,
                color = p.gold,
                modifier = Modifier.background(p.track, PillShape).padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun CompactBadges(row: AchievementRowUi) {
    val p = Logros.palette
    row.tier?.let { tier ->
        val color = trophyTierColor(tier, p)
        Row(
            Modifier.background(p.track, PillShape).padding(horizontal = 6.dp, vertical = 1.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TrophyTierIcon(tier, size = 11.dp, tint = color)
            Text(
                trophyTierLabel(tier),
                style = Logros.type.label.copy(fontSize = 10.sp, lineHeight = 12.sp),
                color = color,
            )
        }
    }
    row.pointsText?.let {
        Text(
            it,
            style = Logros.type.label.copy(fontSize = 10.sp, lineHeight = 12.sp),
            color = p.textMuted,
            modifier = Modifier.background(p.track, PillShape).padding(horizontal = 6.dp, vertical = 1.dp),
        )
    }
    if (row.hardcore) {
        Text(
            "Hardcore",
            style = Logros.type.label.copy(fontSize = 10.sp, lineHeight = 12.sp),
            color = p.gold,
            modifier = Modifier.background(p.track, PillShape).padding(horizontal = 6.dp, vertical = 1.dp),
        )
    }
}

@Composable
private fun RarityBlock(row: AchievementRowUi) {
    val p = Logros.palette
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        row.rarityPercent?.let { pct ->
            ProgressBar(
                fraction = (pct / 100.0).toFloat().coerceIn(0f, 1f),
                color = p.accentLine,
                height = 4.dp,
                trackColor = p.track,
            )
        }
        Text(row.rarityText, style = Logros.type.label, color = p.accentLine)
    }
}
