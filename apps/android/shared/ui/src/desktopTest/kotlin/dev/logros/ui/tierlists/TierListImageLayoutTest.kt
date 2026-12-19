package dev.logros.ui.tierlists

import dev.logros.core.model.Game
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.data.repo.TierListGame
import dev.logros.data.repo.TierListSource
import dev.logros.data.repo.TierListSourceKind
import dev.logros.data.repo.TierListTier
import dev.logros.data.repo.TierListView
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TierListImageLayoutTest {
    private fun game(id: Int) = TierListGame(
        Game(GameKey(Platform.STEAM, id.toString()), "Juego $id", null, null, null, null, 5), false,
    )

    private fun list(size: Int) = TierListView(
        1, "Favoritos", TierListSource(TierListSourceKind.PLAYED),
        listOf(TierListTier(1, "S", "#FF7F7F", List(size, ::game))), emptyList(),
    )

    @Test fun layoutWrapsCoversAt1200() {
        val layout = tierListImageLayout(list(11))
        val row = layout.rows.single()
        val covers = row.covers
        assertEquals(1200, layout.width)
        assertEquals(11, covers.size)
        assertEquals(covers.first().top, covers[9].top)
        assertEquals(covers.first().left, covers.last().left)
        assertTrue(covers.last().top > covers[9].bottom)
        assertTrue(covers.all { it.left > row.label.right && it.right < row.bounds.right && it.bottom < row.bounds.bottom })
    }

    @Test fun emptyTierStillGetsARow() {
        val row = tierListImageLayout(list(0)).rows.single()
        assertTrue(row.covers.isEmpty())
        assertEquals(tierListImageLayout(list(1)).rows.single().bounds, row.bounds)
        assertEquals(156, row.label.height)
    }

    @Test fun heightGrowsWithRows() {
        val view = list(10)
        val one = tierListImageLayout(view)
        val two = tierListImageLayout(view.copy(tiers = view.tiers + TierListTier(2, "A", "#FFBF7F", emptyList())))
        assertTrue(tierListImageLayout(list(11)).height > one.height)
        assertTrue(two.height > one.height)
        assertTrue(two.title.bottom < two.rows.first().bounds.top)
        assertTrue(two.rows.first().bounds.bottom < two.rows.last().bounds.top)
        assertTrue(two.rows.last().bounds.bottom < two.footer.top)
        assertTrue(two.footer.bottom < two.height)
    }

    @Test fun unrankedIsNotIncluded() {
        val view = list(3)
        assertEquals(tierListImageLayout(view), tierListImageLayout(view.copy(unranked = listOf(game(4)))))
    }
}
