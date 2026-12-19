package dev.logros.ui.tierlists

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.logros.core.art.GameArt
import dev.logros.core.model.GameKey
import dev.logros.data.repo.TierListRepository
import dev.logros.data.repo.TierListSummary
import dev.logros.ui.components.InitialFocus
import dev.logros.ui.components.PadButton
import dev.logros.ui.components.PadButtonStyle
import dev.logros.ui.components.focusHalo
import dev.logros.ui.design.BottomSheet
import dev.logros.ui.design.CompletionSeal
import dev.logros.ui.design.CoverArt
import dev.logros.ui.design.GlassPanel
import dev.logros.ui.games.GameListViewModel
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PanelShape
import dev.logros.ui.theme.TileShape
import kotlinx.coroutines.launch

internal class TierListFiles(val open: () -> Unit, val save: (TierListSummary) -> Unit)

@Composable
internal expect fun rememberTierListFiles(vm: TierListsViewModel): TierListFiles

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TierListsScreen(vm: TierListsViewModel, library: GameListViewModel, onOpen: (Long) -> Unit) {
    val state by vm.state.collectAsState()
    val art by library.art.collectAsState(emptyMap())
    val keys = remember(state.items) { state.items.flatMap { it.preview }.map { it.key }.toSet() }
    val completed by remember(library, keys) { library.completedPreviews(keys) }.collectAsState(emptySet())
    val files = rememberTierListFiles(vm)
    val focus = remember { FocusRequester() }
    var creating by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<TierListSummary?>(null) }
    var deleting by remember { mutableStateOf<TierListSummary?>(null) }
    val scope = rememberCoroutineScope()
    val palette = Logros.palette
    InitialFocus(focus)

    LazyVerticalGrid(
        columns = GridCells.Adaptive(290.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(18.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Tier lists", Modifier.align(Alignment.CenterVertically), style = Logros.type.title, color = palette.text)
                PadButton("Nueva tier list", {
                    vm.showMessage(null)
                    creating = true
                }, Modifier.focusRequester(focus))
                PadButton("Importar", files.open, style = PadButtonStyle.OUTLINED)
            }
        }
        if (!creating && editing == null) state.message?.let { message ->
            item(span = { GridItemSpan(maxLineSpan) }) {
                GlassPanel(Modifier.fillMaxWidth()) {
                    Text(message, color = palette.text)
                    PadButton("Cerrar", { vm.showMessage(null) }, style = PadButtonStyle.TEXT)
                }
            }
        }
        if (state.loaded && state.isEmpty) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                GlassPanel(Modifier.fillMaxWidth()) {
                    Text("Aún no tienes tier lists", style = Logros.type.title, color = palette.text)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Crea una para valorar tus juegos: tus platinos, tus 100 % o todo lo que has jugado.",
                        style = Logros.type.body, color = palette.textMuted,
                    )
                }
            }
        }
        items(state.items, key = { it.id }) { item ->
            TierListCard(
                item, art, completed,
                onOpen = { onOpen(item.id) },
                onEdit = {
                    vm.showMessage(null)
                    editing = item
                },
                onExport = { files.save(item) },
                onDelete = { deleting = item },
            )
        }
    }

    val edit = editing
    if (creating || edit != null) {
        TierListFormSheet(edit?.name, edit?.source, state.message, onDismiss = {
            vm.showMessage(null)
            creating = false
            editing = null
        }) { name, source ->
            if (edit == null) vm.create(name, source) != null else vm.update(edit.id, name, source)
        }
    }
    deleting?.let { item ->
        BottomSheet(true, { deleting = null }, "Eliminar") {
            Text(TierListTexts.deleteConfirm(item.name), color = palette.text)
            PadButton("Eliminar", {
                deleting = null
                scope.launch { vm.delete(item.id) }
            })
        }
    }
}

@Composable
private fun TierListCard(
    item: TierListSummary,
    art: Map<GameKey, GameArt>,
    completed: Set<GameKey>,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
) {
    val p = Logros.palette
    var expanded by remember { mutableStateOf(false) }
    GlassPanel(Modifier.fillMaxWidth().focusHalo(PanelShape).clip(PanelShape).clickable(onClick = onOpen)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(item.name, style = Logros.type.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(TierListTexts.sourceLabel(item.source), style = Logros.type.body, color = p.textMuted)
            }
            Box {
                IconButton(onClick = { expanded = true }) {
                    Icon(Icons.Outlined.MoreVert, contentDescription = "Opciones de ${item.name}")
                }
                DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                    DropdownMenuItem({ Text("Editar lista") }, { expanded = false; onEdit() })
                    DropdownMenuItem({ Text("Exportar archivo") }, { expanded = false; onExport() })
                    DropdownMenuItem({ Text("Eliminar", color = p.danger) }, { expanded = false; onDelete() })
                }
            }
        }
        if (item.preview.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                item.preview.forEach { game ->
                    val image = art[game.key]
                    Box(Modifier.weight(1f).aspectRatio(2f / 3f).clip(TileShape)) {
                        CoverArt(game.title, image?.portraitThumbUrl ?: image?.portraitUrl, game.coverUrl, Modifier.fillMaxSize())
                        if (game.key in completed) CompletionSeal(Modifier.align(Alignment.TopEnd).padding(3.dp), 18.dp)
                    }
                }
                if (item.preview.size < 5) Spacer(Modifier.weight((5 - item.preview.size).toFloat()))
            }
        }
        Text(TierListTexts.countLabel(item.ranked, item.total), style = Logros.type.label, color = p.accentLine)
    }
}

@Composable
internal fun TierListEditorPlaceholder(repo: TierListRepository, id: Long, onBack: () -> Unit) {
    val view by remember(repo, id) { repo.observeList(id) }.collectAsState(null)
    val focus = remember { FocusRequester() }
    InitialFocus(focus)
    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(view?.name.orEmpty(), style = Logros.type.title, color = Logros.palette.text)
        PadButton("Volver", onBack, Modifier.focusRequester(focus))
    }
}
