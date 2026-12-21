package dev.logros.ui.tierlists

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import dev.logros.core.art.GameArt
import dev.logros.core.model.GameKey
import dev.logros.data.repo.TierListGame
import dev.logros.data.repo.TierListView
import dev.logros.ui.components.InitialFocus
import dev.logros.ui.components.PadButton
import dev.logros.ui.components.PadButtonStyle
import dev.logros.ui.components.fieldColors
import dev.logros.ui.components.focusHalo
import dev.logros.ui.design.BottomSheet
import dev.logros.ui.design.CompletionSeal
import dev.logros.ui.design.CoverArt
import dev.logros.ui.design.LogrosIcons
import dev.logros.ui.design.glass
import dev.logros.ui.games.GameListViewModel
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PanelShape
import dev.logros.ui.theme.TileShape
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal enum class ImageAction(val title: String, val failure: String) {
    SHARE("Compartir imagen", "No se pudo compartir la imagen."),
    SAVE("Guardar en la galería", "No se pudo guardar la imagen en la galería."),
}

internal fun interface TierListSharing {
    suspend fun export(view: TierListView, covers: Map<GameKey, String?>, action: ImageAction)
}

@Composable
internal expect fun rememberTierListSharing(): TierListSharing?

private enum class Sheet { LEVELS, ADD, EDIT, DELETE }

@Composable
internal fun TierListEditorScreen(
    vm: TierListEditorViewModel,
    library: GameListViewModel,
    onBack: () -> Unit,
    onOpen: (GameKey) -> Unit,
) {
    val state by vm.state.collectAsState()
    val art by library.art.collectAsState(emptyMap())
    val scope = rememberCoroutineScope()
    val files = rememberTierListFiles(vm)
    val sharing = rememberTierListSharing()
    var exporting by remember { mutableStateOf(false) }
    val view = state.view
    var sheet by remember { mutableStateOf<Sheet?>(null) }
    var selected by remember { mutableStateOf<TierListGame?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var trayOpen by remember { mutableStateOf(true) }
    val dismiss = {
        vm.showMessage(null)
        sheet = null
    }
    fun revealTray() {
        vm.setUnrankedFilter("")
        trayOpen = true
    }
    fun move(key: GameKey, target: Long?, index: Int) {
        scope.launch {
            if (vm.move(key, target, index) && target == null) trayOpen = true
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        EditorHeader(
            state.title, view != null, onBack,
            onSheet = { vm.showMessage(null); sheet = it },
            onExport = { files.save(vm.id, state.title) },
            onImage = if (sharing == null || view == null || exporting) null else { action ->
                exporting = true
                vm.showMessage(null)
                scope.launch {
                    try {
                        val covers = view.tiers.flatMap { it.games }.associate { item ->
                            val key = item.game.key
                            key to art[key]?.let { it.portraitUrl ?: it.portraitThumbUrl }
                        }
                        sharing.export(view, covers, action)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        vm.reportFailure(action.failure, e)
                    } finally {
                        exporting = false
                    }
                }
            },
        )
        if (exporting) Text("Preparando imagen…", color = Logros.palette.text)
        if (state.missing && !deleting) Text(TierListTexts.missing, color = Logros.palette.text)
        if (sheet == null) state.message?.let { message ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(message, Modifier.weight(1f), color = Logros.palette.danger)
                PadButton("Cerrar", { vm.showMessage(null) }, style = PadButtonStyle.TEXT)
            }
        }
        if (view != null) {
            TierBoard(state, art, trayOpen, { trayOpen = !trayOpen }, vm::setUnrankedFilter, { selected = it }) {
                move(it.key, (it.target as? TierSlot.Tier)?.id, it.index)
            }
        }
    }
    if (view == null) return
    when (sheet) {
        Sheet.LEVELS -> TierEditorSheet(state.tiers, state.message, dismiss, vm::saveTiers)
        Sheet.ADD -> TierListAddGameSheet(view, library, art, { key ->
            dismiss()
            scope.launch { if (vm.add(key)) revealTray() }
        }, dismiss)
        Sheet.EDIT -> TierListFormSheet(state.title, view.source, state.message, dismiss) { name, source ->
            vm.update(vm.id, name, source)
        }
        Sheet.DELETE -> BottomSheet(true, dismiss, "Eliminar") {
            Text(TierListTexts.deleteConfirm(state.title), color = Logros.palette.text)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PadButton("Cancelar", dismiss, style = PadButtonStyle.TEXT)
                PadButton("Eliminar", {
                    deleting = true
                    dismiss()
                    scope.launch { if (vm.delete(vm.id)) onBack() else deleting = false }
                })
            }
        }
        null -> Unit
    }
    selected?.let { item ->
        val key = item.game.key
        TierMoveSheet(
            item.game.title, state.tiers,
            onMove = { target ->
                selected = null
                move(key, target?.id, target?.games?.size ?: 0)
            },
            onRemove = { selected = null; scope.launch { vm.remove(key) } },
            onOpen = { selected = null; onOpen(key) },
            onDismiss = { selected = null },
        )
    }
}

@Composable
private fun EditorHeader(
    title: String,
    enabled: Boolean,
    onBack: () -> Unit,
    onSheet: (Sheet) -> Unit,
    onExport: () -> Unit,
    onImage: ((ImageAction) -> Unit)?,
) {
    val focus = remember { FocusRequester() }
    InitialFocus(focus)
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onBack, Modifier.focusRequester(focus).focusHalo(TileShape)) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Volver", tint = Logros.palette.text)
        }
        Text(title, Modifier.weight(1f), style = Logros.type.title, color = Logros.palette.text,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (enabled) {
            IconButton({ onSheet(Sheet.LEVELS) }, Modifier.focusHalo(TileShape)) {
                Icon(LogrosIcons.Layers, "Editar niveles", tint = Logros.palette.text)
            }
            IconButton({ onSheet(Sheet.ADD) }, Modifier.focusHalo(TileShape)) {
                Icon(LogrosIcons.Add, "Añadir juego", tint = Logros.palette.accentLine)
            }
            Box {
                IconButton({ menu = true }, Modifier.focusHalo(TileShape)) {
                    Icon(Icons.Outlined.MoreVert, "Opciones de la lista", tint = Logros.palette.text)
                }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("Editar lista") }, { menu = false; onSheet(Sheet.EDIT) })
                    if (onImage != null) ImageAction.entries.forEach { action ->
                        DropdownMenuItem({ Text(action.title) }, { menu = false; onImage(action) })
                    }
                    DropdownMenuItem({ Text("Exportar archivo") }, { menu = false; onExport() })
                    DropdownMenuItem({ Text("Eliminar", color = Logros.palette.danger) }, { menu = false; onSheet(Sheet.DELETE) })
                }
            }
        }
    }
}

private val CoverWidth = 54.dp
private val CoverHeight = 81.dp

@Composable
private fun TierBoard(
    state: TierListEditorState,
    art: Map<GameKey, GameArt>,
    trayOpen: Boolean,
    onToggleTray: () -> Unit,
    onFilter: (String) -> Unit,
    onTap: (TierListGame) -> Unit,
    onDrop: (TierDropResult) -> Unit,
) {
    val drag = remember { TierDragState() }
    // El clic de la portada y el fin del arrastre pueden recibir el mismo evento de soltado.
    var suppressTap by remember { mutableStateOf(false) }
    val tap: (TierListGame) -> Unit = { if (!suppressTap) onTap(it) }
    val scope = rememberCoroutineScope()
    fun endDrag() {
        if (drag.key != null) scope.launch { withFrameNanos { suppressTap = false } }
    }
    val list = rememberLazyListState()
    val tray = rememberLazyGridState()
    val current by rememberUpdatedState(state)
    val drop by rememberUpdatedState(onDrop)
    var origin by remember { mutableStateOf(Offset.Zero) }
    var viewport by remember { mutableStateOf(Rect.Zero) }
    var floating by remember { mutableStateOf<TierListGame?>(null) }
    val density = LocalDensity.current
    val edge = with(density) { 44.dp.toPx() }
    val scrollDirection by remember(drag, edge) {
        derivedStateOf {
            val zone = minOf(edge, viewport.height / 3)
            when {
                drag.key == null || drag.pointer !in viewport -> 0
                drag.pointer.y < viewport.top + zone && list.canScrollBackward -> -1
                drag.pointer.y > viewport.bottom - zone && list.canScrollForward -> 1
                else -> 0
            }
        }
    }
    LaunchedEffect(scrollDirection) {
        if (scrollDirection == 0) return@LaunchedEffect
        val speed = with(density) { 680.dp.toPx() }
        var last = withFrameNanos { it }
        while (scrollDirection != 0) {
            val now = withFrameNanos { it }
            val seconds = ((now - last) / 1_000_000_000f).coerceAtMost(0.05f)
            last = now
            val pointer = drag.pointer
            if (pointer !in viewport) continue
            val zone = minOf(edge, viewport.height / 3)
            val up = (zone - (pointer.y - viewport.top)).coerceAtLeast(0f)
            val down = (zone - (viewport.bottom - pointer.y)).coerceAtLeast(0f)
            if (up != down) list.scrollBy((down - up) / zone * speed * seconds)
        }
    }
    LaunchedEffect(state.unrankedFilter) { tray.scrollToItem(0) }

    // El detector pertenece al tablero: una fila puede salir de la composición mientras se arrastra.
    BoxWithConstraints(
        Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }
            .pointerInput(drag) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { local ->
                        val point = origin + local
                        val (slot, index) = drag.hit(point) ?: return@detectDragGesturesAfterLongPress
                        val games = when (slot) {
                            TierSlot.Unranked -> current.unranked
                            is TierSlot.Tier -> current.tiers.firstOrNull { it.id == slot.id }?.games
                        }
                        games?.getOrNull(index)?.let {
                            suppressTap = true
                            floating = it
                            drag.start(it.game.key, slot, point)
                        }
                    },
                    onDrag = { change, _ ->
                        if (drag.key != null) {
                            change.consume()
                            drag.moveTo(origin + change.position)
                        }
                    },
                    onDragEnd = { endDrag(); floating = null; drag.drop()?.let(drop) },
                    onDragCancel = { endDrag(); floating = null; drag.cancel() },
                )
            },
    ) {
        var searching by remember { mutableStateOf(false) }
        val trayHeight = minOf(146.dp, maxHeight * 0.52f)
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth().onGloballyPositioned { viewport = it.boundsInRoot() },
                state = list, userScrollEnabled = drag.key == null, verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(state.tiers, key = { it.id }) { tier -> TierRow(tier, art, drag, tap) }
            }
            Column(
                Modifier.fillMaxWidth().then(if (trayOpen) Modifier.height(trayHeight) else Modifier)
                    .dropArea(drag, TierSlot.Unranked).glass().padding(start = 8.dp, end = 52.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (searching && trayOpen) {
                        TraySearch(state.unrankedFilter, onFilter, Modifier.weight(1f))
                        PadButton("Cerrar", {
                            searching = false
                            onFilter("")
                        }, style = PadButtonStyle.TEXT)
                    } else {
                        Row(
                            Modifier.weight(1f).heightIn(min = 48.dp).focusHalo(TileShape).clickable(onClick = onToggleTray),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(if (trayOpen) Icons.Outlined.ExpandMore else Icons.Outlined.ExpandLess, null,
                                tint = Logros.palette.accentLine)
                            Text(TierListTexts.unrankedLabel(state.view?.unranked?.size ?: 0),
                                style = Logros.type.label, color = Logros.palette.text)
                        }
                        if (trayOpen) {
                            IconButton({ searching = true }, Modifier.focusHalo(TileShape)) {
                                Icon(LogrosIcons.Search, "Buscar por título", tint = Logros.palette.text)
                            }
                        }
                    }
                }
                if (trayOpen) {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(CoverWidth), state = tray, userScrollEnabled = drag.key == null,
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        itemsIndexed(state.unranked, key = { _, item ->
                            with(item.game.key) { "${platform.name}:$externalId" }
                        }) { index, game ->
                            DraggableCover(game, art[game.game.key], TierSlot.Unranked, index, drag, tap)
                        }
                    }
                }
            }
        }
        val accent = Logros.palette.accentLine
        Canvas(Modifier.fillMaxSize()) {
            val target = drag.insertion ?: return@Canvas
            val r = target.marker.translate(-origin)
            val stroke = 3.dp.toPx()
            if (r.width == 0f) {
                drawLine(accent, Offset(r.left, maxOf(0f, r.top)), Offset(r.left, minOf(viewport.bottom - origin.y, r.bottom)), stroke)
            } else {
                drawRect(accent, r.topLeft, r.size, style = Stroke(stroke))
            }
        }
        floating?.let { game ->
            TierCover(game, art[game.game.key], Modifier.offset {
                val local = drag.pointer - origin
                IntOffset((local.x - CoverWidth.toPx() / 2).toInt(), (local.y - CoverHeight.toPx() * 0.8f).toInt())
            }.alpha(0.92f))
        }
    }
}

@Composable
private fun TraySearch(value: String, onFilter: (String) -> Unit, modifier: Modifier) {
    val focus = remember { FocusRequester() }
    InitialFocus(focus)
    OutlinedTextField(
        value, onFilter, modifier.focusRequester(focus), placeholder = { Text("Buscar por título") },
        singleLine = true, colors = fieldColors(),
    )
}

@Composable
private fun Modifier.dropArea(drag: TierDragState, slot: TierSlot): Modifier {
    DisposableEffect(drag, slot) { onDispose { drag.unregisterContainer(slot) } }
    return onGloballyPositioned { drag.registerContainer(slot, it.boundsInRoot()) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TierRow(
    tier: EditorTier,
    art: Map<GameKey, GameArt>,
    drag: TierDragState,
    onTap: (TierListGame) -> Unit,
) {
    val slot = TierSlot.Tier(tier.id)
    Box(Modifier.fillMaxWidth().dropArea(drag, slot).glass().clip(PanelShape)) {
        Box(Modifier.matchParentSize()) {
            Box(Modifier.width(76.dp).fillMaxHeight().background(tierColor(tier.color)), Alignment.Center) {
                Text(tier.name, Modifier.padding(4.dp), style = Logros.type.title, color = tier.ink,
                    textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
        FlowRow(
            Modifier.fillMaxWidth().padding(start = 84.dp, top = 6.dp, bottom = 6.dp, end = 6.dp)
                .heightIn(min = CoverHeight),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            tier.games.forEachIndexed { index, game ->
                DraggableCover(game, art[game.game.key], slot, index, drag, onTap)
            }
        }
    }
}

@Composable
private fun DraggableCover(
    item: TierListGame,
    art: GameArt?,
    slot: TierSlot,
    index: Int,
    drag: TierDragState,
    onTap: (TierListGame) -> Unit,
) {
    DisposableEffect(drag, slot, index) { onDispose { drag.unregisterItem(slot, index) } }
    TierCover(
        item, art,
        Modifier.onGloballyPositioned {
            // El recorte del viewport no debe alterar el centro de la portada en las filas parciales.
            drag.registerItem(slot, index, Rect(it.positionInRoot(), it.size.toSize()))
        }.focusHalo(TileShape).semantics { contentDescription = item.game.title }
            .clickable { onTap(item) }
            .graphicsLayer { alpha = if (drag.key == item.game.key) 0.25f else 1f },
    )
}

@Composable
private fun TierCover(item: TierListGame, art: GameArt?, modifier: Modifier) {
    Box(modifier.size(CoverWidth, CoverHeight).clip(TileShape)) {
        CoverArt(item.game.title, art?.portraitThumbUrl ?: art?.portraitUrl, item.game.coverUrl, Modifier.fillMaxSize())
        if (item.completed) CompletionSeal(Modifier.align(Alignment.TopEnd).padding(3.dp), 18.dp)
    }
}
