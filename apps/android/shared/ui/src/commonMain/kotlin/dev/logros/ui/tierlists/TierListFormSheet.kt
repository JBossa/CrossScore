package dev.logros.ui.tierlists

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.logros.core.model.Platform
import dev.logros.data.repo.TierListSource
import dev.logros.data.repo.TierListSourceKind
import dev.logros.ui.components.PadButton
import dev.logros.ui.components.PadButtonStyle
import dev.logros.ui.components.fieldColors
import dev.logros.ui.design.BottomSheet
import dev.logros.ui.games.parts.SortMenu
import dev.logros.ui.theme.Logros
import kotlinx.coroutines.launch

@Composable
internal fun TierListFormSheet(
    initialName: String?,
    initialSource: TierListSource?,
    message: String?,
    onDismiss: () -> Unit,
    onSave: suspend (String, TierListSource) -> Boolean,
) {
    val creating = initialName == null
    var name by rememberSaveable { mutableStateOf(initialName.orEmpty()) }
    var kind by rememberSaveable { mutableStateOf(initialSource?.kind ?: TierListSourceKind.PLAYED) }
    var platform by rememberSaveable { mutableStateOf(initialSource?.platform) }
    val platinum = kind == TierListSourceKind.PLATINUM
    val selected = if (platinum) Platform.PSN else platform
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    BottomSheet(
        visible = true,
        title = if (creating) "Nueva tier list" else "Editar lista",
        onDismiss = { if (!saving) onDismiss() },
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("Nombre") },
            singleLine = true,
            colors = fieldColors(),
            modifier = Modifier.fillMaxWidth(),
        )
        Text("Qué juegos entran", color = Logros.palette.text, style = Logros.type.label)
        SortMenu(TierListSourceKind.entries, kind, TierListTexts::kindLabel, { kind = it }) { open ->
            PadButton(TierListTexts.kindLabel(kind), open, Modifier.fillMaxWidth(), style = PadButtonStyle.OUTLINED)
        }
        Text("Plataforma", color = Logros.palette.text, style = Logros.type.label)
        SortMenu(listOf(null) + Platform.entries, selected, TierListTexts::platformLabel, { platform = it }) { open ->
            PadButton(
                TierListTexts.platformLabel(selected), open, Modifier.fillMaxWidth(),
                active = !platinum, style = PadButtonStyle.OUTLINED,
            )
        }
        if (message != null) Text(message, color = Logros.palette.danger)
        PadButton(
            text = if (creating) "Crear" else "Guardar",
            active = !saving && name.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                saving = true
                scope.launch {
                    if (onSave(name.trim(), TierListSource(kind, selected))) onDismiss()
                    saving = false
                }
            },
        )
    }
}
