package dev.logros.ui.tierlists

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.logros.data.repo.TierDraft
import dev.logros.ui.components.PadButton
import dev.logros.ui.components.PadButtonStyle
import dev.logros.ui.components.fieldColors
import dev.logros.ui.components.focusHalo
import dev.logros.ui.design.BottomSheet
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.TileShape
import kotlinx.coroutines.launch

private val palette = listOf(
    "#FF7F7F", "#FFBF7F", "#FFDF7F", "#BFFF7F", "#7FBFFF", "#7FFFFF",
    "#7F7FFF", "#BF7FFF", "#FF7FBF", "#FFFFFF", "#888888", "#242424",
)
private val hexColor = Regex("#[0-9A-Fa-f]{6}")

private class Level(val id: Long?, name: String, color: String) {
    var name by mutableStateOf(name)
    var color by mutableStateOf(color)
    val tooLong get() = name.trim().count { !it.isLowSurrogate() } > 24
    val valid get() = !tooLong && name.isNotBlank() && hexColor.matches(color)
}

@Composable
internal fun TierEditorSheet(
    tiers: List<EditorTier>,
    message: String?,
    onDismiss: () -> Unit,
    onSave: suspend (List<TierDraft>) -> Boolean,
) {
    val levels = remember { mutableStateListOf<Level>().apply { tiers.forEach { add(Level(it.id, it.name, it.color)) } } }
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var warning by remember { mutableStateOf<Level?>(null) }
    val p = Logros.palette
    BottomSheet(true, { if (!saving) onDismiss() }, "Editar niveles", footer = {
        PadButton(
            "Guardar", {
                saving = true
                val drafts = levels.map { TierDraft(it.id, it.name.trim(), it.color.uppercase()) }
                scope.launch {
                    if (onSave(drafts)) onDismiss()
                    saving = false
                }
            },
            Modifier.fillMaxWidth(),
            active = !saving && warning == null && levels.all { it.valid },
        )
    }) {
        levels.forEachIndexed { index, level ->
            key(level) {
                var expanded by remember { mutableStateOf(false) }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Swatch(level.color, "Color de ${level.name}") { expanded = !expanded }
                    OutlinedTextField(
                        value = level.name, onValueChange = { level.name = it }, singleLine = true,
                        isError = level.tooLong,
                        supportingText = if (level.tooLong) { { Text("Máximo 24 caracteres") } } else null,
                        label = { Text("Nivel ${index + 1}") }, colors = fieldColors(),
                        modifier = Modifier.weight(1f),
                    )
                    IconButton({ levels.add(index - 1, levels.removeAt(index)) }, enabled = index > 0) {
                        Icon(Icons.Outlined.ArrowUpward, "Subir ${level.name}")
                    }
                    IconButton({ levels.add(index + 1, levels.removeAt(index)) }, enabled = index < levels.lastIndex) {
                        Icon(Icons.Outlined.ArrowDownward, "Bajar ${level.name}")
                    }
                    IconButton({
                        if (tiers.any { it.id == level.id && it.games.isNotEmpty() }) warning = level
                        else levels.remove(level)
                    }, enabled = levels.size > 1 && warning == null) {
                        Icon(Icons.Outlined.Delete, "Eliminar ${level.name}")
                    }
                }
                if (expanded) ColorOptions(level)
                if (warning == level) {
                    Text("Los juegos de este nivel volverán a Sin clasificar.", color = p.text)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PadButton("Cancelar", { warning = null }, style = PadButtonStyle.TEXT)
                        PadButton("Eliminar", {
                            levels.remove(level)
                            warning = null
                        })
                    }
                }
            }
        }
        PadButton("Añadir nivel", {
            levels.add(Level(null, "Nuevo nivel", palette[levels.size % palette.size]))
        }, active = levels.size < 20, style = PadButtonStyle.OUTLINED)
        if (message != null) Text(message, color = p.danger)
    }
}

@Composable
private fun Swatch(hex: String, description: String, onClick: () -> Unit) {
    val color = if (hexColor.matches(hex)) tierColor(hex) else Logros.palette.track
    Box(
        Modifier.size(40.dp).focusHalo(TileShape).background(color, TileShape)
            .border(1.dp, Logros.palette.outline, TileShape)
            .semantics { contentDescription = description }.clickable(onClick = onClick),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorOptions(level: Level) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        palette.forEach { hex -> Swatch(hex, hex) { level.color = hex } }
    }
    OutlinedTextField(
        value = level.color, onValueChange = { level.color = it }, singleLine = true,
        label = { Text("Color hexadecimal (#RRGGBB)") }, colors = fieldColors(),
        isError = !hexColor.matches(level.color), modifier = Modifier.fillMaxWidth(),
    )
}
