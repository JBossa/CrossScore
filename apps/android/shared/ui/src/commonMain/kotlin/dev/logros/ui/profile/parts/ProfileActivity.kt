package dev.logros.ui.profile.parts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.core.model.RaAwardKind
import dev.logros.ui.components.ProgressRing
import dev.logros.ui.design.GlassPanel
import dev.logros.ui.design.LogrosIcons
import dev.logros.ui.design.focusGlow
import dev.logros.ui.games.GameProgressSegment
import dev.logros.ui.games.parts.CompletionBadge
import dev.logros.ui.games.parts.ConsoleBadges
import dev.logros.ui.games.parts.consoleBadges
import dev.logros.ui.profile.ActivityRowUi
import dev.logros.ui.sync.percentLabel
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.lineOf

const val PROFILE_EMPTY_ACTIVITY_TEXT = "Aún no hay actividad reciente en esta plataforma."

fun profileSubsetBreakdownTag(key: GameKey): String = "profile-subsets-${key.platform.name}-${key.externalId}"
fun profileGlobalRingTag(key: GameKey): String = "profile-global-${key.platform.name}-${key.externalId}"

private val RowShape = RoundedCornerShape(12.dp)
private val ThumbShape = RoundedCornerShape(8.dp)
private val InlineBreakdownMinWidth = 560.dp

/**
 * Actividad del perfil (reciente o catálogo completo) con el desglose circular por juego base y subsets/DLC,
 * insignias de consola y anillo global de progreso, en paridad con la versión de Windows.
 */
@Composable
fun ProfileActivity(
    title: String,
    platform: Platform,
    rows: List<ActivityRowUi>,
    onOpen: (GameKey) -> Unit,
    rowModifier: (Int, ActivityRowUi) -> Modifier,
    modifier: Modifier = Modifier,
    emptyText: String = PROFILE_EMPTY_ACTIVITY_TEXT,
    headerActions: (@Composable RowScope.() -> Unit)? = null,
) {
    val p = Logros.palette
    val platformLine = p.lineOf(platform)
    GlassPanel(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title,
                style = Logros.type.title,
                color = p.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (headerActions != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    content = headerActions,
                )
            }
        }
        if (rows.isEmpty()) {
            Text(
                emptyText,
                style = Logros.type.body,
                color = p.textMuted,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                rows.forEachIndexed { i, row ->
                    key("${row.key.platform.name}:${row.key.externalId}") {
                        ActivityItem(row, platformLine, rowModifier(i, row)) { onOpen(row.key) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActivityItem(
    row: ActivityRowUi,
    platformLine: Color,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val p = Logros.palette
    val t = Logros.type
    val platform = row.key.platform
    val consoles = remember(platform, row.subPlatform) { consoleBadges(platform, row.subPlatform) }
    val detailLine = remember(row.detail, row.playtimeText, row.extra, platform, consoles) {
        buildList {
            if (row.detail.isNotBlank() && (platform == Platform.STEAM || consoles.isEmpty())) add(row.detail)
            if (platform != Platform.STEAM && !row.playtimeText.isNullOrBlank()) add(row.playtimeText)
            if (!row.extra.isNullOrBlank()) add(row.extra)
        }.joinToString(" · ")
    }

    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .focusGlow(RowShape, grow = false, color = platformLine)
            .clip(RowShape)
            .background(p.surfaceRaised.copy(alpha = if (p.isDark) 0.55f else 0.72f))
            .border(1.dp, p.border.copy(alpha = 0.65f), RowShape)
            .clickable(interactionSource = null, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        val inOneRow = maxWidth >= InlineBreakdownMinWidth
        val maxSubsets = when {
            maxWidth >= 860.dp -> 5
            maxWidth >= InlineBreakdownMinWidth -> 4
            maxWidth >= 420.dp -> 5
            else -> 4
        }
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                ActivityThumb(row.coverArtUrl, row.coverUrl)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        row.title,
                        style = t.body.copy(fontWeight = FontWeight.SemiBold),
                        color = p.text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (consoles.isNotEmpty()) ConsoleBadges(consoles)
                    if (detailLine.isNotEmpty()) {
                        Text(
                            detailLine,
                            style = t.label.copy(fontWeight = FontWeight.Normal),
                            color = p.textMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (row.hasBreakdown && inOneRow) {
                    Spacer(Modifier.width(10.dp))
                    SubsetBreakdownRow(
                        row = row,
                        platformLine = platformLine,
                        maxSubsets = maxSubsets,
                        modifier = Modifier.testTag(profileSubsetBreakdownTag(row.key)),
                    )
                    Box(
                        Modifier
                            .padding(horizontal = 8.dp)
                            .width(1.dp)
                            .height(46.dp)
                            .background(p.border),
                    )
                } else {
                    Spacer(Modifier.width(10.dp))
                }
                GlobalProgressBlock(row, platformLine)
            }
            if (row.hasBreakdown && !inOneRow) {
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = p.border)
                Spacer(Modifier.height(8.dp))
                SubsetBreakdownRow(
                    row = row,
                    platformLine = platformLine,
                    maxSubsets = maxSubsets,
                    modifier = Modifier.fillMaxWidth().testTag(profileSubsetBreakdownTag(row.key)),
                )
            }
        }
    }
}

@Composable
private fun GlobalProgressBlock(row: ActivityRowUi, platformLine: Color) {
    val p = Logros.palette
    val t = Logros.type
    val summary = row.percent?.let { "Global · ${row.progress} · ${percentLabel(it)}" } ?: "Global · ${row.progress}"
    Column(
        Modifier
            .width(86.dp)
            .testTag(profileGlobalRingTag(row.key))
            .semantics(mergeDescendants = true) { contentDescription = summary },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        ProgressRing(
            percent = row.percent,
            size = 44.dp,
            color = platformLine,
            label = percentLabel(row.percent),
            trackColor = p.track,
            cap = StrokeCap.Round,
            strokeWidth = 3.5.dp,
            fontSize = 10.5.sp,
        )
        Text(
            row.progress,
            style = t.label.copy(fontWeight = FontWeight.SemiBold),
            color = p.text,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
        if (row.hasBreakdown) {
            Text(
                "Global",
                style = t.label.copy(fontSize = 10.sp, fontWeight = FontWeight.Normal),
                color = p.textMuted,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun SubsetBreakdownRow(
    row: ActivityRowUi,
    platformLine: Color,
    maxSubsets: Int,
    modifier: Modifier = Modifier,
) {
    val platform = row.key.platform
    val subsets = row.segments
    val visibleCount = if (subsets.size <= maxSubsets) subsets.size else (maxSubsets - 1).coerceAtLeast(1)
    // De derecha a izquierda: el juego base queda junto al global, en la misma columna en todas las
    // filas, y los subsets se extienden hacia la izquierda.
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (visibleCount < subsets.size) {
            RemainingSubsetsItem(subsets.drop(visibleCount))
        }
        subsets.take(visibleCount).asReversed().forEach { segment ->
            when {
                segment.isBase && row.baseCompleted -> CompletedSubsetItem(segment, platform, platformLine, subset = false)
                !segment.isBase && subsetHasBadge(segment, platform) ->
                    CompletedSubsetItem(segment, platform, platformLine, subset = true)
                else -> SubsetRingItem(segment, platformLine)
            }
        }
    }
}

// En RA solo hay insignia si el subset tiene premio (RA no lo otorga a sets de menos de 6 logros);
// si no, se muestra el anillo de progreso normal.
private fun subsetHasBadge(segment: GameProgressSegment, platform: Platform): Boolean = when (platform) {
    Platform.RETROACHIEVEMENTS -> segment.completionAward != null
    Platform.STEAM -> segment.completed
    else -> false
}

@Composable
private fun CompletedSubsetItem(
    segment: GameProgressSegment,
    platform: Platform,
    platformLine: Color,
    subset: Boolean,
) {
    val p = Logros.palette
    val t = Logros.type
    val milestone = if (segment.isBase) {
        when (platform) {
            Platform.PSN -> "Platino"
            Platform.RETROACHIEVEMENTS -> "Masterizado"
            Platform.XBOX -> "Mítico"
            Platform.STEAM -> "Completado"
        }
    } else if (segment.raAward?.kind == RaAwardKind.MASTERED) {
        "Masterizado"
    } else {
        "Completado"
    }
    val summary = "${segment.name} · ${segment.progress.earned}/${segment.progress.total} · ${percentLabel(segment.progress.percent)} · $milestone"
    Column(
        Modifier
            .width(56.dp)
            .semantics(mergeDescendants = true) { contentDescription = summary },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            Modifier
                .size(36.dp)
                .background(p.surface, CircleShape)
                .border(2.4.dp, platformLine, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            CompletionBadge(platform, milestone, subset = subset, size = 20.dp)
        }
        Text(
            if (segment.isBase) "Base" else segment.name,
            style = t.label.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Normal),
            color = p.textMuted,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SubsetRingItem(segment: GameProgressSegment, platformLine: Color) {
    val p = Logros.palette
    val t = Logros.type
    val summary = "${segment.name} · ${segment.progress.earned}/${segment.progress.total} · ${percentLabel(segment.progress.percent)}"
    Column(
        Modifier
            .width(56.dp)
            .semantics(mergeDescendants = true) { contentDescription = summary },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        ProgressRing(
            percent = segment.progress.percent,
            size = 36.dp,
            color = platformLine,
            label = percentLabel(segment.progress.percent),
            trackColor = p.track,
            cap = StrokeCap.Round,
            strokeWidth = 3.dp,
            fontSize = 9.sp,
        )
        Text(
            if (segment.isBase) "Base" else segment.name,
            style = t.label.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Normal),
            color = p.textMuted,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun RemainingSubsetsItem(remaining: List<GameProgressSegment>) {
    val p = Logros.palette
    val t = Logros.type
    Column(
        Modifier
            .width(48.dp)
            .semantics(mergeDescendants = true) { contentDescription = "${remaining.size} subsets adicionales" },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            Modifier
                .size(36.dp)
                .background(p.surface, CircleShape)
                .border(1.5.dp, p.border, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "+${remaining.size}",
                style = t.label.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                color = p.text,
                maxLines = 1,
                softWrap = false,
            )
        }
        Text(
            "Más",
            style = t.label.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Normal),
            color = p.textMuted,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

@Composable
private fun ActivityThumb(artUrl: String?, fallbackUrl: String?) {
    val p = Logros.palette
    var artFailed by remember(artUrl) { mutableStateOf(false) }
    var fallbackFailed by remember(fallbackUrl) { mutableStateOf(false) }
    Box(
        Modifier
            .size(width = 44.dp, height = 60.dp)
            .clip(ThumbShape)
            .background(p.track)
            .border(1.dp, p.border, ThumbShape),
        contentAlignment = Alignment.Center,
    ) {
        when {
            artUrl != null && !artFailed -> AsyncImage(
                model = artUrl,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                onError = { artFailed = true },
            )
            fallbackUrl != null && !fallbackFailed -> AsyncImage(
                model = fallbackUrl,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                onError = { fallbackFailed = true },
            )
            else -> Icon(
                LogrosIcons.Games,
                contentDescription = null,
                tint = p.accentLine,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
