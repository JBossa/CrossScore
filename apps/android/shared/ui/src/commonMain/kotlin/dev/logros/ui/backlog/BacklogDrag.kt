package dev.logros.ui.backlog

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/**
 * Estado de arrastrar y soltar para reordenar la lista priorizada del backlog en un [LazyListState].
 *
 * Mantiene el orden en vivo mientras dura el gesto y conserva brevemente el orden soltado hasta que
 * [BacklogStore] emite la lista persistida, evitando parpadeos al soltar.
 */
internal class BacklogDragState(
    val listState: LazyListState,
    private val onReorder: (List<Long>) -> Unit,
) {
    var draggingId by mutableStateOf<Long?>(null)
        private set
    var dragOffsetY by mutableFloatStateOf(0f)
        private set
    var orderedIds by mutableStateOf<List<Long>?>(null)
        private set

    private var initialIds: List<Long> = emptyList()
    private var pendingPersistIds: List<Long>? = null
    private var currentRows: List<BacklogRowUi> = emptyList()
    private var canReorderNow: Boolean = false

    fun syncRows(rows: List<BacklogRowUi>, canReorder: Boolean) {
        currentRows = rows
        canReorderNow = canReorder
        val incomingIds = rows.map { it.entry.game.id }
        if (!canReorder) {
            draggingId = null
            dragOffsetY = 0f
            orderedIds = null
            pendingPersistIds = null
            return
        }
        val pending = pendingPersistIds
        if (pending != null) {
            if (incomingIds == pending || incomingIds.toSet() != pending.toSet()) {
                pendingPersistIds = null
                if (draggingId == null) orderedIds = null
            }
        } else if (draggingId != null) {
            val active = orderedIds
            if (active == null || active.toSet() != incomingIds.toSet()) {
                cancelDrag()
            }
        }
    }

    fun displayedRows(sourceRows: List<BacklogRowUi>): List<BacklogRowUi> {
        val ids = orderedIds ?: return sourceRows
        if (ids.size != sourceRows.size) return sourceRows
        val byId = sourceRows.associateBy { it.entry.game.id }
        val reordered = ids.mapNotNull { byId[it] }
        if (reordered.size != sourceRows.size) return sourceRows
        return reordered.mapIndexed { index, row ->
            row.copy(
                priorityRank = index + 1,
                isNextToPlay = index == 0,
                canMoveUp = index > 0,
                canMoveDown = index < reordered.lastIndex,
            )
        }
    }

    fun startDrag(id: Long): Boolean {
        if (!canReorderNow) return false
        val ids = orderedIds ?: currentRows.map { it.entry.game.id }
        if (id !in ids) return false
        initialIds = ids
        orderedIds = ids
        pendingPersistIds = null
        draggingId = id
        dragOffsetY = 0f
        return true
    }

    fun startDragAt(pointerY: Float): Boolean {
        if (!canReorderNow) return false
        val listY = pointerY - listState.layoutInfo.beforeContentPadding
        val hit = listState.layoutInfo.visibleItemsInfo.firstOrNull { item ->
            listY >= item.offset && listY <= item.offset + item.size
        } ?: return false
        val id = hit.key as? Long ?: return false
        return startDrag(id)
    }

    fun onDrag(deltaY: Float): Boolean {
        val activeId = draggingId ?: return false
        dragOffsetY += deltaY
        return trySwap(activeId)
    }

    fun onAutoScroll(scrolledPx: Float): Boolean {
        val activeId = draggingId ?: return false
        if (scrolledPx == 0f) return false
        dragOffsetY += scrolledPx
        return trySwap(activeId)
    }

    fun trySwap(activeId: Long? = draggingId): Boolean {
        val targetId = activeId ?: return false
        val ids = orderedIds ?: return false
        val currentIndex = ids.indexOf(targetId)
        if (currentIndex < 0) return false
        val visible = listState.layoutInfo.visibleItemsInfo
        val draggedInfo = visible.firstOrNull { it.key == targetId } ?: return false
        // Espera a que LazyColumn refleje el intercambio previo antes de medir vecinos de nuevo.
        if (draggedInfo.index != currentIndex) return false

        val draggedCenter = draggedInfo.offset + dragOffsetY + draggedInfo.size / 2f
        val targetInfo = when {
            dragOffsetY > 0f -> visible.firstOrNull { it.index == currentIndex + 1 }
                ?.takeIf { draggedCenter > it.offset + it.size / 2f }
            dragOffsetY < 0f -> visible.firstOrNull { it.index == currentIndex - 1 }
                ?.takeIf { draggedCenter < it.offset + it.size / 2f }
            else -> null
        } ?: return false

        val updated = ids.toMutableList()
        val moved = updated.removeAt(currentIndex)
        updated.add(targetInfo.index, moved)
        orderedIds = updated
        dragOffsetY += (draggedInfo.offset - targetInfo.offset)
        val firstIndex = listState.firstVisibleItemIndex
        if (currentIndex == firstIndex || targetInfo.index == firstIndex) {
            listState.requestScrollToItem(firstIndex, listState.firstVisibleItemScrollOffset)
        }
        return true
    }

    fun edgeScrollDelta(edgeZonePx: Float, maxStepPx: Float): Float {
        val activeId = draggingId ?: return 0f
        val info = listState.layoutInfo
        val draggedInfo = info.visibleItemsInfo.firstOrNull { it.key == activeId } ?: return 0f
        val top = draggedInfo.offset + dragOffsetY
        val bottom = top + draggedInfo.size
        val start = info.viewportStartOffset.toFloat()
        val end = info.viewportEndOffset.toFloat()
        return when {
            top < start + edgeZonePx && listState.canScrollBackward -> {
                val ratio = ((start + edgeZonePx - top) / edgeZonePx).coerceIn(0f, 1f)
                -maxStepPx * ratio
            }
            bottom > end - edgeZonePx && listState.canScrollForward -> {
                val ratio = ((bottom - (end - edgeZonePx)) / edgeZonePx).coerceIn(0f, 1f)
                maxStepPx * ratio
            }
            else -> 0f
        }
    }

    fun endDrag() {
        val activeId = draggingId ?: return
        val finalIds = orderedIds
        draggingId = null
        dragOffsetY = 0f
        if (finalIds != null && finalIds != initialIds && activeId in finalIds) {
            pendingPersistIds = finalIds
            onReorder(finalIds)
        } else {
            orderedIds = null
            pendingPersistIds = null
        }
    }

    fun cancelDrag() {
        draggingId = null
        dragOffsetY = 0f
        orderedIds = null
        pendingPersistIds = null
    }
}

@Composable
internal fun rememberBacklogDragState(
    listState: LazyListState,
    rows: List<BacklogRowUi>,
    canReorder: Boolean,
    onReorder: (List<Long>) -> Unit,
    onSwapHaptic: () -> Unit = {},
): BacklogDragState {
    val latestReorder by rememberUpdatedState(onReorder)
    val latestHaptic by rememberUpdatedState(onSwapHaptic)
    val state = remember(listState) {
        BacklogDragState(listState) { ids -> latestReorder(ids) }
    }
    state.syncRows(rows, canReorder)

    val density = LocalDensity.current
    LaunchedEffect(state.draggingId) {
        if (state.draggingId == null) return@LaunchedEffect
        val edgeZonePx = with(density) { 48.dp.toPx() }
        val maxStepPx = with(density) { 14.dp.toPx() }
        while (state.draggingId != null) {
            withFrameNanos { }
            val step = state.edgeScrollDelta(edgeZonePx, maxStepPx)
            if (step != 0f) {
                val scrolled = listState.scrollBy(step)
                if (state.onAutoScroll(scrolled)) latestHaptic()
            }
        }
    }
    return state
}
