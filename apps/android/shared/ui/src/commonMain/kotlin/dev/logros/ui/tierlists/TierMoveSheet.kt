package dev.logros.ui.tierlists

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.logros.ui.components.PadButton
import dev.logros.ui.components.PadButtonStyle
import dev.logros.ui.components.focusHalo
import dev.logros.ui.design.BottomSheet
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.TileShape

internal fun tierColor(hex: String) = Color(0xff000000L or hex.drop(1).toLong(16))
internal val EditorTier.ink get() = if (usesDarkText) Color.Black else Color.White

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TierMoveSheet(
    title: String,
    tiers: List<EditorTier>,
    onMove: (EditorTier?) -> Unit,
    onRemove: () -> Unit,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
) {
    BottomSheet(true, onDismiss, "Mover a…") {
        Text(title, color = Logros.palette.text, style = Logros.type.title)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            tiers.forEach { tier ->
                Button(
                    onClick = { onMove(tier) },
                    modifier = Modifier.widthIn(min = 76.dp).heightIn(min = 52.dp).focusHalo(TileShape),
                    shape = TileShape,
                    colors = ButtonDefaults.buttonColors(containerColor = tierColor(tier.color), contentColor = tier.ink),
                ) { Text(tier.name, style = Logros.type.title) }
            }
        }
        PadButton("Sin clasificar", { onMove(null) }, Modifier.fillMaxWidth(), style = PadButtonStyle.OUTLINED)
        PadButton("Quitar de la lista", onRemove, Modifier.fillMaxWidth(), style = PadButtonStyle.OUTLINED)
        PadButton("Abrir ficha", onOpen, Modifier.fillMaxWidth(), style = PadButtonStyle.TEXT)
    }
}
