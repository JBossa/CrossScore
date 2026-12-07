package dev.logros.ui.shell

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.logros.core.model.GameKey
import dev.logros.data.repo.GameWithProgress
import dev.logros.ui.components.InitialFocus
import dev.logros.ui.components.PadButton
import dev.logros.ui.components.PadButtonStyle
import dev.logros.ui.components.fieldColors
import dev.logros.ui.components.fieldFocusHalo
import dev.logros.ui.design.PlatformTag
import dev.logros.ui.design.focusGlow
import dev.logros.ui.design.glass
import dev.logros.ui.games.catalog.foldGameTitle
import dev.logros.ui.sync.percentLabel
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PanelShape

@Composable
internal fun GameSearchDialog(
    library: List<GameWithProgress>?,
    onOpenGame: (GameKey) -> Unit,
    onSearchCatalog: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val terms = remember(query) { foldGameTitle(query).split(Regex("\\s+")).filter(String::isNotEmpty) }
    val matches = remember(library, terms) {
        if (terms.isEmpty()) emptyList() else library.orEmpty().asSequence()
            .map { it to foldGameTitle(it.game.title) }
            .filter { (_, title) -> terms.all { it in title } }
            .sortedBy { (_, title) -> title }
            .map { (item, _) -> item }
            .take(40).toList()
    }
    Dialog(onDismissRequest = onDismiss) {
        val input = remember { FocusRequester() }
        val results = rememberLazyListState()
        val keyboard = LocalSoftwareKeyboardController.current
        InitialFocus(input)
        LaunchedEffect(terms, matches.isNotEmpty()) {
            if (matches.isNotEmpty()) results.scrollToItem(0)
        }
        Column(
            Modifier.widthIn(max = 520.dp).fillMaxWidth().glass(PanelShape).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Buscar juegos", style = Logros.type.title, color = Logros.palette.text)
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().focusRequester(input).fieldFocusHalo().testTag("search-games.query"),
                label = { Text("Título") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                colors = fieldColors(),
            )
            when {
                terms.isEmpty() -> Text("Escribe un título para buscar en tu biblioteca.", color = Logros.palette.textMuted)
                library == null -> Text("Cargando biblioteca…", color = Logros.palette.textMuted)
                matches.isEmpty() -> Text("No hay coincidencias en tu biblioteca.", color = Logros.palette.textMuted)
                else -> LazyColumn(Modifier.heightIn(max = 172.dp), state = results) {
                    items(matches, key = { "${it.game.key.platform}:${it.game.key.externalId}" }) { item ->
                        Row(
                            Modifier.fillMaxWidth().focusGlow(PanelShape, grow = false)
                                .clickable(role = Role.Button) { onOpenGame(item.game.key) }
                                .testTag("search-games.result.${item.game.key.platform}.${item.game.key.externalId}")
                                .padding(vertical = 9.dp, horizontal = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PlatformTag(item.game.key.platform)
                            Column(Modifier.weight(1f)) {
                                Text(item.game.title, color = Logros.palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                item.game.subPlatform?.takeIf(String::isNotBlank)?.let {
                                    Text(it, style = Logros.type.label, color = Logros.palette.textMuted)
                                }
                            }
                            if (item.base.percent != null) Text(
                                percentLabel(item.base.percent),
                                style = Logros.type.label,
                                color = Logros.palette.textMuted,
                            )
                        }
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (terms.isNotEmpty()) PadButton("Buscar en IGDB", onClick = { onSearchCatalog(query.trim()) })
                PadButton("Cerrar", onClick = onDismiss, style = PadButtonStyle.OUTLINED)
            }
        }
    }
}
