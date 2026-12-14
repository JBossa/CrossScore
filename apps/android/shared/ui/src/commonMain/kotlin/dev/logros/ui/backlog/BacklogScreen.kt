package dev.logros.ui.backlog

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DragIndicator
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.logros.core.model.GameKey
import dev.logros.ui.components.PadButton
import dev.logros.ui.components.PadButtonStyle
import dev.logros.ui.components.fieldColors
import dev.logros.ui.components.fieldFocusHalo
import dev.logros.ui.design.LogrosIcons
import dev.logros.ui.design.Pill
import dev.logros.ui.design.PillEmphasis
import dev.logros.ui.design.PlatformTag
import dev.logros.ui.design.bringIntoViewWithHalo
import dev.logros.ui.design.focusGlow
import dev.logros.ui.design.glass
import dev.logros.ui.design.widenBy
import dev.logros.ui.games.parts.PsnProfilesLinkSheet
import dev.logros.ui.input.Hint
import dev.logros.ui.input.HintAction
import dev.logros.ui.input.PadAction
import dev.logros.ui.input.PlatformBackHandler
import dev.logros.ui.input.onPadAction
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PillShape
import dev.logros.ui.theme.TileShape

const val BACKLOG_TITLE = "Backlog"
const val BACKLOG_EMPTY_TEXT = "Todavía no has guardado juegos para después."
const val BACKLOG_NO_MATCH_TEXT = "Ningún juego coincide con este filtro."

const val BACKLOG_COUNT_TAG = "backlog-count"
const val BACKLOG_SORT_TAG = "backlog-sort"
const val BACKLOG_SEARCH_FIELD_TAG = "backlog-search-field"
const val BACKLOG_SEARCH_BUTTON_TAG = "backlog-search-button"
const val BACKLOG_SEARCH_STATUS_TAG = "backlog-search-status"
const val BACKLOG_CONFIGURE_IGDB_TAG = "backlog-configure-igdb"
const val BACKLOG_EMPTY_SEARCH_CTA_TAG = "backlog-empty-search-cta"

fun backlogTabTag(tab: BacklogTab): String = "backlog-tab-${tab.name}"
fun backlogRowTag(id: Long): String = "backlog-row-$id"
fun backlogDragHandleTag(id: Long): String = "backlog-drag-handle-$id"
fun backlogMoveUpTag(id: Long): String = "backlog-move-up-$id"
fun backlogMoveDownTag(id: Long): String = "backlog-move-down-$id"
fun backlogOpenTrackedTag(id: Long): String = "backlog-open-tracked-$id"
fun backlogRowInfoTag(id: Long): String = "backlog-row-info-$id"
fun backlogRowRemoveTag(id: Long): String = "backlog-row-remove-$id"
fun backlogResultTag(id: Long): String = "backlog-result-$id"
fun backlogResultInfoTag(id: Long): String = "backlog-result-info-$id"
fun backlogFilterTag(filter: BacklogFilter): String = when (filter) {
    BacklogFilter.All -> "backlog-filter-ALL"
    is BacklogFilter.OnPlatform -> "backlog-filter-${filter.platform.name}"
    BacklogFilter.Undecided -> "backlog-filter-UNDECIDED"
}

val BACKLOG_HINTS: List<Hint> = listOf(
    Hint(HintAction.CONFIRM, "Planear"),
    Hint(HintAction.SORT, "Ordenar"),
    Hint(HintAction.SYNC, "Sincronizar"),
)

private val EdgeRoom = 14.dp
private val HaloRoom = 12.dp

/**
 * Pantalla de Backlog (puerto Compose de `BacklogPage` de Windows):
 * - Pestaña «Mi lista» con prioridad curada («Siguiente»), filtro por plataforma, orden, reordenado,
 *   apertura de juego ya presente en biblioteca, ficha de información y eliminación.
 * - Pestaña «Buscador» conectada al catálogo IGDB (con debounce y búsqueda inicial opcional desde
 *   el buscador global) para planear nuevos títulos.
 */
@Composable
fun BacklogScreen(
    vm: BacklogViewModel,
    onOpenGame: (GameKey) -> Unit = {},
    onOpenSettings: () -> Unit = {},
    initialQuery: String? = null,
) {
    val ui by vm.state.collectAsState()
    val searchFieldFocus = remember { FocusRequester() }
    var focusSearchOnTab by remember { mutableStateOf(false) }
    var lastInitialQuery by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(vm) {
        vm.refreshCatalogStatus()
    }

    LaunchedEffect(initialQuery) {
        if (initialQuery == null) {
            lastInitialQuery = null
        } else if (initialQuery != lastInitialQuery) {
            lastInitialQuery = initialQuery
            vm.openSearch(initialQuery)
        }
    }

    LaunchedEffect(ui.tab, focusSearchOnTab) {
        if (ui.tab == BacklogTab.SEARCH && focusSearchOnTab) {
            focusSearchOnTab = false
            runCatching { searchFieldFocus.requestFocus() }
        }
    }

    PlatformBackHandler(enabled = ui.tab == BacklogTab.SEARCH && ui.sheet == null) {
        vm.selectTab(BacklogTab.LIST)
    }

    Box(
        Modifier
            .fillMaxSize()
            .onPadAction { action ->
                if (ui.sheet != null) return@onPadAction false
                when (action) {
                    PadAction.BACK -> if (ui.tab == BacklogTab.SEARCH) vm.selectTab(BacklogTab.LIST) else return@onPadAction false
                    PadAction.SORT -> if (ui.tab == BacklogTab.LIST) vm.cycleSort() else return@onPadAction false
                    else -> return@onPadAction false
                }
                true
            },
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(EdgeRoom),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BacklogHeader(
                loaded = ui.loaded,
                count = ui.totalCount,
                activeTab = ui.tab,
                onOpenSearch = {
                    focusSearchOnTab = true
                    vm.selectTab(BacklogTab.SEARCH)
                },
                onCloseSearch = { vm.selectTab(BacklogTab.LIST) },
            )

            when (ui.tab) {
                BacklogTab.LIST -> BacklogListTab(
                    ui = ui,
                    onFilter = vm::setFilter,
                    onCycleSort = vm::cycleSort,
                    onGoToSearch = {
                        focusSearchOnTab = true
                        vm.selectTab(BacklogTab.SEARCH)
                    },
                    onEdit = vm::openEditor,
                    onInfo = vm::openInfo,
                    onMoveUp = vm::moveEntryUp,
                    onMoveDown = vm::moveEntryDown,
                    onReorder = vm::reorderEntries,
                    onRemove = vm::removeEntry,
                    onOpenGame = onOpenGame,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
                BacklogTab.SEARCH -> BacklogSearchTab(
                    ui = ui,
                    searchFieldFocus = searchFieldFocus,
                    onQueryChange = vm::onSearchQueryChange,
                    onSearch = vm::searchNow,
                    onConfigureIgdb = onOpenSettings,
                    onOpenEditor = vm::openEditor,
                    onOpenInfo = vm::openInfo,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
        }

        val sheet = ui.sheet
        if (sheet != null && ui.psnGuideLinkOpen) {
            val currentUrl = when (sheet) {
                is BacklogSheet.Editor -> sheet.state.customPsnProfilesUrl
                is BacklogSheet.Info -> sheet.state.customPsnProfilesUrl
            }
            PsnProfilesLinkSheet(
                currentUrl = currentUrl,
                save = vm::saveCustomPsnProfilesUrl,
                onDismiss = vm::closePsnGuideLinkEditor,
            )
        } else {
            when (sheet) {
                is BacklogSheet.Editor -> BacklogEditorSheet(
                    state = sheet.state,
                    onSelectPlatform = vm::selectEditorPlatform,
                    onSave = vm::saveEditor,
                    onRemove = vm::removeFromEditor,
                    onOpenInfo = vm::switchSheetToInfo,
                    onOpenTracked = onOpenGame,
                    onEditPsnGuide = vm::openPsnGuideLinkEditor,
                    onDismiss = vm::dismissSheet,
                )
                is BacklogSheet.Info -> BacklogInfoSheet(
                    state = sheet.state,
                    onStepImage = vm::stepInfoImage,
                    onSelectImage = vm::selectInfoImage,
                    onOpenEditor = vm::switchSheetToEditor,
                    onOpenTracked = onOpenGame,
                    onEditPsnGuide = vm::openPsnGuideLinkEditor,
                    onDismiss = vm::dismissSheet,
                )
                null -> Unit
            }
        }
    }
}

@Composable
private fun BacklogHeader(
    loaded: Boolean,
    count: Int,
    activeTab: BacklogTab,
    onOpenSearch: () -> Unit,
    onCloseSearch: () -> Unit,
) {
    val p = Logros.palette
    if (activeTab == BacklogTab.SEARCH) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SmallIconAction(
                description = "Volver al backlog",
                testTag = backlogTabTag(BacklogTab.LIST),
                onClick = onCloseSearch,
            ) {
                Icon(
                    Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = null,
                    tint = p.text,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                "Buscar juegos",
                style = Logros.type.display.copy(lineHeight = 36.sp),
                color = p.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        return
    }
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.Bottom) {
            Text(
                BACKLOG_TITLE,
                style = Logros.type.display.copy(lineHeight = 36.sp),
                color = p.text,
                maxLines = 1,
                modifier = Modifier.alignByBaseline(),
            )
            Spacer(Modifier.width(12.dp))
            Text(
                if (loaded) backlogCountText(count) else "",
                style = Logros.type.body,
                color = p.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.alignByBaseline().testTag(BACKLOG_COUNT_TAG),
            )
        }
        Pill(
            text = "Buscar juegos",
            modifier = Modifier
                .testTag(backlogTabTag(BacklogTab.SEARCH))
                .focusGlow(PillShape, grow = false)
                .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onOpenSearch),
            emphasis = PillEmphasis.GLASS,
            leading = {
                Icon(
                    Icons.Outlined.Search,
                    contentDescription = null,
                    tint = p.accentLine,
                    modifier = Modifier.size(16.dp),
                )
            },
        )
    }
}

@Composable
private fun BacklogListTab(
    ui: BacklogUiState,
    onFilter: (BacklogFilter) -> Unit,
    onCycleSort: () -> Unit,
    onGoToSearch: () -> Unit,
    onEdit: (BacklogTitle) -> Unit,
    onInfo: (BacklogTitle) -> Unit,
    onMoveUp: (Long) -> Unit,
    onMoveDown: (Long) -> Unit,
    onReorder: (List<Long>) -> Unit,
    onRemove: (Long) -> Unit,
    onOpenGame: (GameKey) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = Logros.palette
    val listState = rememberLazyListState()
    val haptic = LocalHapticFeedback.current
    val dragState = rememberBacklogDragState(
        listState = listState,
        rows = ui.rows,
        canReorder = ui.canReorder,
        onReorder = onReorder,
        onSwapHaptic = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
    )
    val visibleRows = dragState.displayedRows(ui.rows)

    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (ui.totalCount > 0) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .widenBy(EdgeRoom)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = EdgeRoom),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ui.availableFilters.forEach { filter ->
                    Pill(
                        text = backlogFilterLabel(filter),
                        modifier = Modifier
                            .testTag(backlogFilterTag(filter))
                            .bringIntoViewWithHalo(horizontal = EdgeRoom, top = HaloRoom, bottom = HaloRoom)
                            .focusGlow(PillShape, grow = false)
                            .selectable(
                                selected = ui.filter == filter,
                                interactionSource = null,
                                indication = null,
                                role = Role.Tab,
                                onClick = { onFilter(filter) },
                            ),
                        emphasis = if (ui.filter == filter) PillEmphasis.ACCENT else PillEmphasis.GLASS,
                    )
                }
                Spacer(Modifier.width(6.dp))
                Pill(
                    text = backlogSortLabel(ui.sort),
                    modifier = Modifier
                        .testTag(BACKLOG_SORT_TAG)
                        .bringIntoViewWithHalo(horizontal = EdgeRoom, top = HaloRoom, bottom = HaloRoom)
                        .focusGlow(PillShape, grow = false)
                        .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onCycleSort),
                    emphasis = PillEmphasis.GLASS,
                    leading = {
                        Icon(
                            LogrosIcons.Sort,
                            contentDescription = null,
                            tint = p.accentLine,
                            modifier = Modifier.size(14.dp),
                        )
                    },
                )
            }
        }

        ui.listError?.let { error ->
            Text(error, style = Logros.type.body, color = p.danger)
        }

        if (ui.loaded && visibleRows.isEmpty()) {
            val isListEmpty = ui.totalCount == 0
            EmptyBacklogCard(
                text = if (isListEmpty) BACKLOG_EMPTY_TEXT else BACKLOG_NO_MATCH_TEXT,
                showSearchAction = isListEmpty,
                onSearchClick = onGoToSearch,
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(ui.canReorder) {
                        if (!ui.canReorder) return@pointerInput
                        detectDragGesturesAfterLongPress(
                            onDragStart = { offset ->
                                if (dragState.startDragAt(offset.y)) {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                }
                            },
                            onDrag = { change, dragAmount ->
                                if (dragState.draggingId != null) {
                                    change.consume()
                                    if (dragState.onDrag(dragAmount.y)) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                }
                            },
                            onDragEnd = { dragState.endDrag() },
                            onDragCancel = { dragState.cancelDrag() },
                        )
                    },
                contentPadding = PaddingValues(vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(visibleRows, key = { it.entry.game.id }) { row ->
                    val id = row.entry.game.id
                    val isDragging = dragState.draggingId == id
                    val rowModifier = Modifier
                        .then(if (isDragging) Modifier else Modifier.animateItem())
                        .zIndex(if (isDragging) 1f else 0f)
                        .graphicsLayer {
                            if (isDragging) {
                                translationY = dragState.dragOffsetY
                                scaleX = 1.015f
                                scaleY = 1.015f
                                shadowElevation = 12.dp.toPx()
                                shape = TileShape
                            }
                        }
                    BacklogEntryRow(
                        row = row,
                        showPriorityRank = ui.sort == BacklogSort.PRIORITY,
                        canDrag = ui.canReorder,
                        isDragging = isDragging,
                        onDragStart = {
                            if (dragState.startDrag(id)) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                        },
                        onDragDelta = { delta ->
                            if (dragState.onDrag(delta)) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        },
                        onDragEnd = { dragState.endDrag() },
                        onDragCancel = { dragState.cancelDrag() },
                        onEdit = { onEdit(row.entry.game) },
                        onInfo = { onInfo(row.entry.game) },
                        onMoveUp = { onMoveUp(id) },
                        onMoveDown = { onMoveDown(id) },
                        onRemove = { onRemove(id) },
                        onOpenTracked = row.trackedGameKey?.let { key -> { onOpenGame(key) } },
                        modifier = rowModifier,
                    )
                }
            }
        }
    }
}

@Composable
private fun BacklogEntryRow(
    row: BacklogRowUi,
    showPriorityRank: Boolean,
    canDrag: Boolean,
    isDragging: Boolean,
    onDragStart: () -> Unit,
    onDragDelta: (Float) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    onEdit: () -> Unit,
    onInfo: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
    onOpenTracked: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val p = Logros.palette
    val entry = row.entry
    Row(
        modifier
            .fillMaxWidth()
            .testTag(backlogRowTag(entry.game.id))
            .bringIntoViewWithHalo(top = HaloRoom, bottom = HaloRoom)
            .focusGlow(TileShape, grow = false)
            .glass(TileShape)
            .then(if (isDragging) Modifier.border(1.5.dp, p.accentLine, TileShape) else Modifier)
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onEdit)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (canDrag) {
            Box(
                Modifier
                    .size(width = 26.dp, height = 44.dp)
                    .testTag(backlogDragHandleTag(entry.game.id))
                    .semantics(mergeDescendants = true) {
                        contentDescription = "Arrastrar para reordenar ${entry.game.name}"
                    }
                    .pointerInput(entry.game.id, canDrag) {
                        detectVerticalDragGestures(
                            onDragStart = { onDragStart() },
                            onVerticalDrag = { change, dragAmount ->
                                change.consume()
                                onDragDelta(dragAmount)
                            },
                            onDragEnd = onDragEnd,
                            onDragCancel = onDragCancel,
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Outlined.DragIndicator,
                    contentDescription = null,
                    tint = if (isDragging) p.accentLine else p.textMuted,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        if (showPriorityRank) {
            Box(
                Modifier
                    .size(28.dp)
                    .background(
                        if (row.isNextToPlay) p.accentSoft else p.track,
                        CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "${row.priorityRank}",
                    style = Logros.type.label,
                    color = if (row.isNextToPlay) p.accentLine else p.textMuted,
                )
            }
        }

        BacklogCoverThumbnail(url = entry.game.coverUrl, width = 42.dp, height = 58.dp)

        Column(
            Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    entry.game.name,
                    style = Logros.type.body.copy(fontWeight = FontWeight.SemiBold),
                    color = p.text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (row.isNextToPlay) {
                    Text(
                        "Siguiente",
                        style = Logros.type.label.copy(fontSize = 11.sp),
                        color = p.onAccent,
                        modifier = Modifier
                            .background(p.accentFill, PillShape)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                entry.appPlatform?.let { platform ->
                    PlatformTag(platform, size = 16.dp)
                }
                Text(
                    entry.planText,
                    style = Logros.type.label.copy(fontWeight = FontWeight.Normal),
                    color = p.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            row.trackedCaption?.let { caption ->
                Text(
                    caption,
                    style = Logros.type.label.copy(fontSize = 11.sp),
                    color = p.accentLine,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (row.canMoveUp) {
                SmallIconAction(
                    description = "Subir prioridad de ${entry.game.name}",
                    testTag = backlogMoveUpTag(entry.game.id),
                    onClick = onMoveUp,
                ) {
                    Icon(Icons.Outlined.KeyboardArrowUp, contentDescription = null, tint = p.text, modifier = Modifier.size(18.dp))
                }
            }
            if (row.canMoveDown) {
                SmallIconAction(
                    description = "Bajar prioridad de ${entry.game.name}",
                    testTag = backlogMoveDownTag(entry.game.id),
                    onClick = onMoveDown,
                ) {
                    Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = null, tint = p.text, modifier = Modifier.size(18.dp))
                }
            }
            if (onOpenTracked != null) {
                SmallIconAction(
                    description = "Abrir ${entry.game.name} en biblioteca",
                    testTag = backlogOpenTrackedTag(entry.game.id),
                    onClick = onOpenTracked,
                ) {
                    Icon(LogrosIcons.Games, contentDescription = null, tint = p.accentLine, modifier = Modifier.size(17.dp))
                }
            }
            SmallIconAction(
                description = "Ver información de ${entry.game.name}",
                testTag = backlogRowInfoTag(entry.game.id),
                onClick = onInfo,
            ) {
                Icon(Icons.Outlined.Info, contentDescription = null, tint = p.text, modifier = Modifier.size(17.dp))
            }
            SmallIconAction(
                description = "Quitar ${entry.game.name} de mi lista",
                testTag = backlogRowRemoveTag(entry.game.id),
                onClick = onRemove,
            ) {
                Icon(Icons.Outlined.Delete, contentDescription = null, tint = p.textMuted, modifier = Modifier.size(17.dp))
            }
        }
    }
}

@Composable
private fun BacklogSearchTab(
    ui: BacklogUiState,
    searchFieldFocus: FocusRequester,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onConfigureIgdb: () -> Unit,
    onOpenEditor: (BacklogTitle) -> Unit,
    onOpenInfo: (BacklogTitle) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = Logros.palette
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = ui.searchQuery,
                onValueChange = onQueryChange,
                placeholder = { Text("Título del juego") },
                singleLine = true,
                colors = fieldColors(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                modifier = Modifier
                    .weight(1f)
                    .testTag(BACKLOG_SEARCH_FIELD_TAG)
                    .focusRequester(searchFieldFocus)
                    .fieldFocusHalo()
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown &&
                            (event.key == Key.Enter || event.key == Key.NumPadEnter)
                        ) {
                            onSearch()
                            true
                        } else {
                            false
                        }
                    },
            )
            PadButton(
                text = "Buscar",
                onClick = onSearch,
                modifier = Modifier.testTag(BACKLOG_SEARCH_BUTTON_TAG),
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (ui.searching) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = p.accentLine,
                )
            }
            Text(
                ui.searchStatus,
                style = Logros.type.body,
                color = p.textMuted,
                modifier = Modifier.testTag(BACKLOG_SEARCH_STATUS_TAG),
            )
        }

        if (!ui.igdbConfigured) {
            PadButton(
                text = "Configurar IGDB",
                onClick = onConfigureIgdb,
                style = PadButtonStyle.OUTLINED,
                modifier = Modifier.testTag(BACKLOG_CONFIGURE_IGDB_TAG),
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = 2.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(ui.searchResults, key = { it.id }) { title ->
                BacklogSearchResultRow(
                    title = title,
                    inBacklog = title.id in ui.savedIds,
                    onOpenEditor = { onOpenEditor(title) },
                    onOpenInfo = { onOpenInfo(title) },
                )
            }
        }
    }
}

@Composable
private fun BacklogSearchResultRow(
    title: BacklogTitle,
    inBacklog: Boolean,
    onOpenEditor: () -> Unit,
    onOpenInfo: () -> Unit,
) {
    val p = Logros.palette
    Row(
        Modifier
            .fillMaxWidth()
            .testTag(backlogResultTag(title.id))
            .bringIntoViewWithHalo(top = HaloRoom, bottom = HaloRoom)
            .focusGlow(TileShape, grow = false)
            .glass(TileShape)
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onOpenEditor)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BacklogCoverThumbnail(url = title.coverUrl, width = 42.dp, height = 58.dp)
        Column(
            Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    title.name,
                    style = Logros.type.body.copy(fontWeight = FontWeight.SemiBold),
                    color = p.text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (inBacklog) {
                    Text(
                        "En tu lista",
                        style = Logros.type.label.copy(fontSize = 11.sp),
                        color = p.accentLine,
                        modifier = Modifier
                            .background(p.accentSoft, RoundedCornerShape(50))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
            Text(
                title.platformsText,
                style = Logros.type.label.copy(fontWeight = FontWeight.Normal),
                color = p.textMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        SmallIconAction(
            description = "Ver información de ${title.name}",
            testTag = backlogResultInfoTag(title.id),
            onClick = onOpenInfo,
        ) {
            Icon(Icons.Outlined.Info, contentDescription = null, tint = p.text, modifier = Modifier.size(17.dp))
        }
    }
}

@Composable
private fun EmptyBacklogCard(
    text: String,
    showSearchAction: Boolean,
    onSearchClick: () -> Unit,
) {
    val p = Logros.palette
    Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .glass()
                .padding(horizontal = 28.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                Modifier.size(56.dp).background(p.accentSoft, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (showSearchAction) LogrosIcons.Games else LogrosIcons.NoMatch,
                    contentDescription = null,
                    tint = p.accentLine,
                    modifier = Modifier.size(28.dp),
                )
            }
            Text(text, style = Logros.type.body, color = p.text, textAlign = TextAlign.Center)
            if (showSearchAction) {
                PadButton(
                    text = "Buscar juegos",
                    onClick = onSearchClick,
                    modifier = Modifier.testTag(BACKLOG_EMPTY_SEARCH_CTA_TAG),
                )
            }
        }
    }
}
