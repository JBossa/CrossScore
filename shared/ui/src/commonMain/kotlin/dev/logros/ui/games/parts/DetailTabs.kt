package dev.logros.ui.games.parts

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.logros.ui.design.Pill
import dev.logros.ui.design.PillEmphasis
import dev.logros.ui.design.focusGlow
import dev.logros.ui.games.DetailTab
import dev.logros.ui.theme.PillShape

/** Pestañas Base / DLC del detalle: pastillas con «<título> <ganados>/<total>». */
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
            Pill(
                "${tab.title} ${tab.progress.earned}/${tab.progress.total}",
                Modifier
                    .focusGlow(PillShape, grow = false)
                    .selectable(
                        selected = isSelected,
                        interactionSource = null,
                        indication = null,
                        role = Role.Tab,
                        onClick = { onSelect(index) },
                    ),
                emphasis = if (isSelected) PillEmphasis.ACCENT else PillEmphasis.GLASS,
            )
        }
    }
}
