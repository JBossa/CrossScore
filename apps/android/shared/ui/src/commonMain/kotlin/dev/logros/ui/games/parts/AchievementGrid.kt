package dev.logros.ui.games.parts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.logros.core.model.AchievementKey
import dev.logros.core.model.Platform
import dev.logros.core.model.Tier
import dev.logros.ui.design.LogrosIcons
import dev.logros.ui.design.TrophyTierBadge
import dev.logros.ui.design.bringIntoViewWithHalo
import dev.logros.ui.design.focusGlow
import dev.logros.ui.games.AchievementRowUi
import dev.logros.ui.games.achievementRowTag
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.LogrosPalette
import dev.logros.ui.theme.TileShape

internal val BadgeShape = RoundedCornerShape(12.dp)
private val GrayscaleFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })

/** Color del borde de 3 dp de un logro ganado; null si aún no está ganado. */
internal fun earnedRimColor(row: AchievementRowUi, palette: LogrosPalette): Color? {
    if (!row.earned) return null
    return when (row.key.game.platform) {
        Platform.PSN -> when (row.tier) {
            Tier.PLATINUM -> palette.platinum
            Tier.GOLD -> palette.gold
            Tier.SILVER -> palette.silver
            Tier.BRONZE -> palette.bronze
            null -> palette.earnedRim
        }
        Platform.RETROACHIEVEMENTS -> if (row.hardcore) palette.gold else palette.silver
        Platform.STEAM, Platform.XBOX -> palette.earnedRim
    }
}

/** Una columna en pantallas estrechas y varias en horizontal. El foco y los toques seleccionan el logro. */
@Composable
fun AchievementGrid(
    rows: List<AchievementRowUi>,
    rarest: AchievementKey?,
    state: LazyGridState,
    cellModifier: (Int, AchievementRowUi) -> Modifier,
    onActivate: (AchievementRowUi) -> Unit,
    modifier: Modifier = Modifier,
    selectedKey: AchievementKey? = null,
) {
    val palette = Logros.palette
    LazyVerticalGrid(
        columns = GridCells.Adaptive(224.dp),
        state = state,
        modifier = modifier,
        contentPadding = PaddingValues(5.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        itemsIndexed(
            rows,
            key = { _, row -> "${row.key.game.platform.name}:${row.key.game.externalId}:${row.key.externalId}" },
        ) { index, row ->
            val isSelected = row.key == selectedKey
            val state = when {
                row.masked -> "Oculto"
                row.hardcore -> "Hardcore"
                row.earned -> "Desbloqueado"
                else -> "Pendiente"
            }
            ListItem(
                headlineContent = { Text(row.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = { Text(state, style = Logros.type.label, color = palette.textMuted) },
                leadingContent = { AchievementBadge(row, 38.dp) },
                trailingContent = if (row.earned && row.key == rarest) ({
                    Icon(LogrosIcons.Star, "Logro más raro obtenido", tint = palette.gold, modifier = Modifier.size(18.dp))
                }) else null,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(achievementRowTag(row.key))
                    .then(cellModifier(index, row))
                    .bringIntoViewWithHalo()
                    .focusGlow(TileShape, grow = false)
                    .clip(TileShape)
                    .clickable(role = Role.Button) { onActivate(row) }
                    .semantics { selected = isSelected },
                colors = ListItemDefaults.colors(containerColor = if (isSelected) palette.accentSoft else palette.surface),
            )
        }
    }
}

/** Insignia de logro reutilizable (64 dp en cuadrícula, 44–96 dp en el panel). */
@Composable
internal fun AchievementBadge(
    row: AchievementRowUi,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val p = Logros.palette
    val rim = earnedRimColor(row, p)
    val borderMod = if (rim != null) Modifier.border(2.dp, rim, BadgeShape) else Modifier
    var iconFailed by remember(row.iconUrl) { mutableStateOf(false) }
    Box(
        modifier
            .size(size)
            .background(p.track, BadgeShape)
            .then(borderMod),
        contentAlignment = Alignment.Center,
    ) {
        when {
            row.masked -> Icon(
                LogrosIcons.Lock,
                contentDescription = null,
                tint = p.textMuted,
                modifier = Modifier.size(size * 0.42f),
            )
            row.iconUrl != null && !iconFailed -> AsyncImage(
                model = row.iconUrl,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(if (rim != null) 2.dp else 0.dp)
                    .clip(RoundedCornerShape(if (rim != null) 9.dp else 12.dp)),
                contentScale = ContentScale.Crop,
                colorFilter = if (row.earned) null else GrayscaleFilter,
                alpha = if (row.earned) 1f else 0.45f,
                onError = { iconFailed = true },
            )
            else -> Icon(
                LogrosIcons.Trophy,
                contentDescription = null,
                tint = (rim ?: p.textMuted).copy(alpha = if (row.earned) 1f else 0.45f),
                modifier = Modifier.size(size * 0.44f),
            )
        }
        if (!row.masked && row.tier != null) {
            val badgeSize = (size * 0.34f).coerceIn(16.dp, 24.dp)
            TrophyTierBadge(
                tier = row.tier,
                size = badgeSize,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(2.dp)
                    .alpha(if (row.earned) 1f else 0.78f),
            )
        }
    }
}
