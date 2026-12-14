package dev.logros.ui.games.parts

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import dev.logros.ui.design.completionColor
import dev.logros.ui.design.LogrosIcons
import dev.logros.ui.design.focusGlow
import dev.logros.ui.games.DetailTab
import dev.logros.ui.sync.percentLabel
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PillShape

/** Grupos del juego con el conteo de logros y el estado de completado. */
@Composable
fun DetailTabs(
    tabs: List<DetailTab>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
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
            FilterChip(
                selected = isSelected,
                onClick = { onSelect(index) },
                label = { Text("${tab.title} ${tab.progress.earned}/${tab.progress.total}$hardcore") },
                modifier = Modifier
                    .focusGlow(PillShape, grow = false)
                    .semantics {
                        stateDescription = when {
                            tab.completed -> "Completado"
                            percent != null -> "${percentLabel(percent)}, ${tab.remaining} pendientes"
                            else -> "Sin logros"
                        }
                    },
                leadingIcon = if (tab.completed) ({
                    Icon(LogrosIcons.Check, null, tint = completionColor(Logros.palette.isDark), modifier = Modifier.size(16.dp))
                }) else null,
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = Logros.palette.surface,
                    selectedContainerColor = Logros.palette.accentSoft,
                    selectedLabelColor = Logros.palette.text,
                ),
                border = null,
            )
        }
    }
}
