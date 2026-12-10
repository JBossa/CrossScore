package dev.logros.ui.profile.parts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.ui.components.ProgressBar
import dev.logros.ui.design.GlassPanel
import dev.logros.ui.design.LogrosIcons
import dev.logros.ui.design.focusGlow
import dev.logros.ui.games.parts.CompletionBadge
import dev.logros.ui.games.parts.ConsoleBadges
import dev.logros.ui.games.parts.GameProgressBar
import dev.logros.ui.games.parts.consoleBadges
import dev.logros.ui.profile.ActivityRowUi
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.lineOf

const val PROFILE_EMPTY_ACTIVITY_TEXT = "Aún no hay actividad reciente en esta plataforma."

private val RowShape = RoundedCornerShape(12.dp)
private val ThumbShape = RoundedCornerShape(8.dp)

/**
 * Actividad reciente del perfil en un panel de vidrio: cada fila muestra la carátula/arte, el título, el detalle, una
 * barra fina del color de la plataforma y el progreso a la derecha.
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
) {
    val p = Logros.palette
    val platformLine = p.lineOf(platform)
    GlassPanel(modifier.fillMaxWidth()) {
        Text(
            title,
            style = Logros.type.title,
            color = p.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(bottom = 10.dp),
        )
        if (rows.isEmpty()) {
            Text(
                emptyText,
                style = Logros.type.body,
                color = p.textMuted,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
    val extraGroups = row.segments.filterNot { it.isBase }
    val completedGroups = extraGroups.count { it.completed }
    Row(
        modifier
            .fillMaxWidth()
            .focusGlow(RowShape, grow = false)
            .clip(RowShape)
            .background(p.surfaceRaised.copy(alpha = if (p.isDark) 0.55f else 0.7f))
            .clickable(interactionSource = null, indication = null, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ActivityThumb(row.coverArtUrl, row.coverUrl)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                row.title,
                style = t.body.copy(fontWeight = FontWeight.SemiBold),
                color = p.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (row.detail.isNotEmpty() && (platform == Platform.STEAM || consoles.isEmpty())) {
                Text(
                    row.detail,
                    style = t.label.copy(fontWeight = FontWeight.Normal),
                    color = p.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (consoles.isNotEmpty()) ConsoleBadges(consoles)
            if (row.segments.isNotEmpty()) {
                GameProgressBar(row.segments, platform, Modifier.fillMaxWidth().padding(top = 2.dp))
            } else {
                row.percent?.let { pct ->
                    ProgressBar(
                        fraction = (pct / 100.0).toFloat(),
                        color = platformLine,
                        height = 3.dp,
                        trackColor = p.track,
                    )
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                row.progress,
                style = t.body.copy(fontWeight = FontWeight.SemiBold),
                color = p.text,
                maxLines = 1,
            )
            if (row.baseCompleted || completedGroups > 0) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (row.baseCompleted) CompletionBadge(platform, "Juego base completado")
                    if (completedGroups > 0 && (platform == Platform.STEAM || platform == Platform.RETROACHIEVEMENTS)) {
                        CompletionBadge(platform, "$completedGroups de ${extraGroups.size} grupos completados", subset = true)
                    }
                }
            }
            row.extra?.let {
                Text(
                    it,
                    style = t.label,
                    color = p.accentLine,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun ActivityThumb(artUrl: String?, fallbackUrl: String?) {
    val p = Logros.palette
    var artFailed by remember(artUrl) { mutableStateOf(false) }
    var fallbackFailed by remember(fallbackUrl) { mutableStateOf(false) }
    Box(
        Modifier
            .size(width = 44.dp, height = 56.dp)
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
