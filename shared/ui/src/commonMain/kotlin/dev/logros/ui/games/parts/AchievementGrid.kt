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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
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

/**
 * Cuadrícula perezosa de insignias de logros: 64 dp con borde de 3 dp en los ganados, escala de grises y α 0,45 en
 * los no ganados, candado en los ocultos sin revelar y halo dorado suave en el logro más raro ganado.
 */
@Composable
fun AchievementGrid(
    rows: List<AchievementRowUi>,
    rarest: AchievementKey?,
    state: LazyGridState,
    cellModifier: (Int, AchievementRowUi) -> Modifier,
    onActivate: (AchievementRowUi) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(72.dp),
        state = state,
        modifier = modifier,
        contentPadding = PaddingValues(10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        itemsIndexed(
            rows,
            key = { _, row -> "${row.key.game.platform.name}:${row.key.game.externalId}:${row.key.externalId}" },
        ) { index, row ->
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                AchievementCell(
                    row = row,
                    isRarest = row.earned && row.key == rarest,
                    modifier = Modifier
                        .testTag(achievementRowTag(row.key))
                        .then(cellModifier(index, row))
                        .bringIntoViewWithHalo(horizontal = 8.dp, top = 8.dp, bottom = 8.dp)
                        .focusGlow(BadgeShape)
                        .clickable(
                            interactionSource = null,
                            indication = null,
                            role = Role.Button,
                            onClick = { onActivate(row) },
                        ),
                )
            }
        }
    }
}

@Composable
private fun AchievementCell(
    row: AchievementRowUi,
    isRarest: Boolean,
    modifier: Modifier,
) {
    val p = Logros.palette
    val rarestGlow = if (isRarest) {
        Modifier.drawBehind {
            val outline = BadgeShape.createOutline(size, layoutDirection, this)
            drawOutline(outline, p.gold.copy(alpha = 0.32f), style = Stroke(10.dp.toPx()))
        }
    } else {
        Modifier
    }
    AchievementBadge(
        row = row,
        size = 64.dp,
        modifier = modifier.then(rarestGlow),
    )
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
    val borderMod = if (rim != null) Modifier.border(3.dp, rim, BadgeShape) else Modifier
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
                    .padding(if (rim != null) 3.dp else 0.dp)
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
