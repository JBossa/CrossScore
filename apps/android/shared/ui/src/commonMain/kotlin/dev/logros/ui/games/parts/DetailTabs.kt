package dev.logros.ui.games.parts

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import dev.logros.core.model.Platform
import dev.logros.ui.design.Pill
import dev.logros.ui.design.PillEmphasis
import dev.logros.ui.design.focusGlow
import dev.logros.ui.games.DetailTab
import dev.logros.ui.sync.percentLabel
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PillShape
import dev.logros.ui.theme.lineOf

/** Pestañas Base / DLC del detalle: pastillas con «<título> <ganados>/<total>». */
@Composable
fun DetailTabs(
    tabs: List<DetailTab>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    platform: Platform? = null,
) {
    Row(
        modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        tabs.forEachIndexed { index, tab ->
            val isSelected = index == selected
            val percent = tab.progress.percent
            val hardcore = tab.hardcoreEarned?.takeIf { it > 0 }?.let { " · $it Hardcore" }.orEmpty()
            Pill(
                "${tab.title} ${tab.progress.earned}/${tab.progress.total}$hardcore",
                Modifier
                    .focusGlow(PillShape, grow = false)
                    .semantics {
                        stateDescription = when {
                            tab.completed -> "Completado"
                            percent != null -> "${percentLabel(percent)}, ${tab.remaining} pendientes"
                            else -> "Sin logros"
                        }
                    }
                    .selectable(
                        selected = isSelected,
                        interactionSource = null,
                        indication = null,
                        role = Role.Tab,
                        onClick = { onSelect(index) },
                    ),
                emphasis = if (isSelected) PillEmphasis.ACCENT else PillEmphasis.GLASS,
                leading = if (platform != null && percent != null) ({
                    val palette = Logros.palette
                    CircularProgressIndicator(
                        progress = { (percent / 100).toFloat() },
                        modifier = Modifier.size(16.dp),
                        color = when {
                            isSelected -> palette.onAccent
                            tab.completed -> palette.success
                            else -> palette.lineOf(platform)
                        },
                        trackColor = if (isSelected) palette.onAccent.copy(alpha = 0.28f) else palette.track,
                        strokeWidth = 2.dp,
                        gapSize = 0.dp,
                    )
                }) else null,
            )
        }
    }
}
