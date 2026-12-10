package dev.logros.ui.games.parts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.logros.ui.design.BottomSheet
import dev.logros.ui.design.DataChip
import dev.logros.ui.design.focusGlow
import dev.logros.ui.games.AchievementRowUi
import dev.logros.ui.games.DetailUi
import dev.logros.ui.games.catalog.GameGuides
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.TileShape
import kotlinx.datetime.LocalDate

@Composable
internal fun GameInformation(
    detail: DetailUi,
    catalogStatus: String?,
    canMatch: Boolean,
    canCustomizeBanner: Boolean,
    guides: GameGuides = GameGuides.Empty,
    guidesLoading: Boolean = false,
    canManageGuides: Boolean = false,
    hasCustomPsnGuide: Boolean = false,
    translate: suspend (String) -> String,
    onDismiss: () -> Unit,
    onMatch: () -> Unit,
    onBanner: () -> Unit,
    onOpenGuideUrl: (String) -> Unit = {},
    onEditPsnGuide: () -> Unit = {},
    onScreenshot: (Int) -> Unit,
    onGroup: (Int) -> Unit,
    onAchievement: (AchievementRowUi) -> Unit,
) {
    val info = detail.catalog
    val header = detail.header
    val original = info.summary
    var summary by remember(original, info.translateSummary) { mutableStateOf(original) }
    LaunchedEffect(original, info.translateSummary) {
        if (original != null && info.translateSummary) summary = translate(original)
    }
    BottomSheet(visible = true, onDismiss = onDismiss, title = "Información del juego") {
        if (header.completion == null) {
            header.completionText?.let { Text(it, style = Logros.type.label, color = Logros.palette.textMuted) }
        }
        GameTimeSection(detail)
        DetailGroupBreakdown(detail, onGroup)
        val consoles = consoleBadges(header.platform, header.subPlatform)
        if (consoles.isNotEmpty()) {
            Text("Consolas", style = Logros.type.title, color = Logros.palette.text)
            ConsoleBadges(consoles)
        }
        if (info.releaseDate != null || header.hardcore?.let { it.total > 0 } == true) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                info.releaseDate?.let { DataChip("Lanzamiento", formatCatalogDate(it)) }
                header.hardcore?.takeIf { it.total > 0 }?.let { DataChip("Hardcore", "${it.earned}/${it.total}") }
            }
        }
        summary?.let { Text(it, style = Logros.type.body, color = Logros.palette.text) }
        CatalogField("Géneros", info.genres)
        CatalogField("Desarrollo", info.developers)
        CatalogField("Publicación", info.publishers)
        if (info.screenshots.isNotEmpty()) {
            Text("Capturas", style = Logros.type.title, color = Logros.palette.text)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                itemsIndexed(info.screenshots, key = { _, url -> url }) { index, url ->
                    GameArtwork(
                        listOf(ArtworkSource(url)),
                        Modifier.width(150.dp).aspectRatio(16f / 9f).focusGlow(TileShape).clip(TileShape)
                            .background(Logros.palette.track).clickable(role = Role.Button) { onScreenshot(index) },
                        description = "Captura ${index + 1} de ${info.screenshots.size}",
                    )
                }
            }
        }
        AchievementPreview("Desbloqueos recientes", detail.recentUnlocks, onAchievement)
        AchievementPreview("Pendientes", detail.pendingPreview, onAchievement)
        if (guides.hasAny || guidesLoading) {
            Text("Guías", style = Logros.type.title, color = Logros.palette.text)
            GameGuidesLinks(guides = guides, loading = guidesLoading, onOpenUrl = onOpenGuideUrl)
        }
        catalogStatus?.let { Text(it, style = Logros.type.label, color = Logros.palette.textMuted) }
        if (canMatch || canCustomizeBanner || canManageGuides) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (canMatch) TextButton(onClick = onMatch) {
                    Text(if (info.igdbId == null) "Vincular con IGDB" else "Corregir coincidencia de IGDB")
                }
                if (canCustomizeBanner) TextButton(onClick = onBanner) { Text("Cambiar banner") }
                if (canManageGuides) TextButton(onClick = onEditPsnGuide) {
                    Text(if (hasCustomPsnGuide) "Editar guía de PSNProfiles" else "Enlazar guía de PSNProfiles")
                }
            }
        }
    }
}

@Composable
private fun CatalogField(label: String, values: List<String>) {
    if (values.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = Logros.type.label, color = Logros.palette.textMuted)
        Text(values.joinToString(", "), style = Logros.type.body, color = Logros.palette.text)
    }
}

@Composable
private fun AchievementPreview(title: String, rows: List<AchievementRowUi>, onAchievement: (AchievementRowUi) -> Unit) {
    if (rows.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = Logros.type.title, color = Logros.palette.text)
        for (row in rows) {
            Row(
                Modifier.fillMaxWidth().focusGlow(TileShape, grow = false).clip(TileShape)
                    .clickable(role = Role.Button) { onAchievement(row) }.padding(vertical = 6.dp, horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AchievementBadge(row, 32.dp)
                Column(Modifier.weight(1f)) {
                    Text(row.name, style = Logros.type.body, color = Logros.palette.text,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    row.timeText?.let { Text(it, style = Logros.type.label, color = Logros.palette.textMuted) }
                }
                if (row.hardcore) Text("Hardcore", style = Logros.type.label, color = Logros.palette.textMuted)
                else if (!row.masked) row.pointsText?.let { Text(it, style = Logros.type.label, color = Logros.palette.textMuted) }
            }
        }
    }
}

internal fun formatCatalogDate(value: String): String = runCatching {
    val date = LocalDate.parse(value)
    "${date.day}/${date.month.ordinal + 1}/${date.year}"
}.getOrDefault(value)
