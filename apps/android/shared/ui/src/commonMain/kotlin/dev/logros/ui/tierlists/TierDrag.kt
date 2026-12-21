package dev.logros.ui.tierlists

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import dev.logros.core.model.GameKey

sealed interface TierSlot {
    data class Tier(val id: Long) : TierSlot
    data object Unranked : TierSlot
}

data class TierDropResult(val key: GameKey, val target: TierSlot, val index: Int)

internal data class Insertion(val slot: TierSlot, val index: Int, val marker: Rect)

/** Todas las coordenadas están en la raíz. El índice de origen se conserva aunque su fila salga de la vista. */
class TierDragState {
    private val containers = mutableMapOf<TierSlot, Rect>()
    private val items = mutableMapOf<TierSlot, MutableMap<Int, Rect>>()
    private var origin: TierSlot? = null
    private var sourceIndex = -1
    private var moved = false
    var key by mutableStateOf<GameKey?>(null)
        private set
    var pointer by mutableStateOf(Offset.Zero)
        private set
    internal var insertion by mutableStateOf<Insertion?>(null)
        private set

    fun registerContainer(slot: TierSlot, bounds: Rect) {
        if (containers.put(slot, bounds) != bounds) refresh()
    }

    fun registerItem(slot: TierSlot, index: Int, bounds: Rect) {
        if (items.getOrPut(slot) { mutableMapOf() }.put(index, bounds) != bounds) refresh()
    }

    internal fun unregisterContainer(slot: TierSlot) {
        containers.remove(slot)
        items.remove(slot)
        refresh()
    }

    internal fun unregisterItem(slot: TierSlot, index: Int) {
        items[slot]?.remove(index)
        refresh()
    }

    internal fun hit(point: Offset): Pair<TierSlot, Int>? {
        val slot = containers.entries.firstOrNull { point in it.value }?.key ?: return null
        val index = items[slot]?.entries?.firstOrNull { point in it.value }?.key ?: return null
        return slot to index
    }

    fun start(key: GameKey, from: TierSlot, pointer: Offset) {
        origin = from
        sourceIndex = items[from]?.entries?.firstOrNull { pointer in it.value }?.key ?: -1
        this.key = key
        moved = false
        this.pointer = pointer
        refresh()
    }

    fun moveTo(pointer: Offset) {
        if (pointer != this.pointer) moved = true
        this.pointer = pointer
        refresh()
    }

    fun drop(): TierDropResult? {
        val game = key ?: return null
        val result = insertion?.takeIf {
            moved && (it.slot != origin || (it.slot != TierSlot.Unranked && it.index != sourceIndex))
        }?.let { TierDropResult(game, it.slot, it.index) }
        cancel()
        return result
    }

    fun cancel() {
        key = null
        origin = null
        insertion = null
        sourceIndex = -1
    }

    private fun refresh() {
        if (key == null) return
        insertion = containers.entries.firstOrNull { pointer in it.value }?.let { (slot, bounds) ->
            val result = insertionAt(slot, bounds)
            // El orden de la bandeja lo decide el core. Toda su superficie acepta la devolución.
            if (slot == TierSlot.Unranked) result.copy(marker = bounds) else result
        }
    }

    private fun insertionAt(slot: TierSlot, bounds: Rect): Insertion {
        val boxes = items[slot]?.entries.orEmpty().sortedBy { it.key }
        if (boxes.isEmpty()) return Insertion(slot, 0, bounds)
        var start = 0
        while (true) {
            val line = boxes[start].value
            var end = start + 1
            while (end < boxes.size && boxes[end].value.top < line.bottom) end++
            // La mitad del hueco entre dos líneas separa sus zonas de caída.
            if (end < boxes.size && pointer.y >= (line.bottom + boxes[end].value.top) / 2) {
                start = end
                continue
            }
            val next = (start until end).firstOrNull { pointer.x < boxes[it].value.center.x }
            val last = boxes[end - 1]
            val x = if (next != null) boxes[next].value.left else last.value.right
            val raw = if (next != null) boxes[next].key else last.key + 1
            val index = if (slot == origin && sourceIndex in 0 until raw) raw - 1 else raw
            return Insertion(slot, index, Rect(x, line.top, x, line.bottom))
        }
    }
}
