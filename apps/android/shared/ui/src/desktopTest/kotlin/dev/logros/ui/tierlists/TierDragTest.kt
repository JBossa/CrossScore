package dev.logros.ui.tierlists

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TierDragTest {
    private val key = GameKey(Platform.STEAM, "1")
    private val tier = TierSlot.Tier(1)
    private val drag = TierDragState().apply {
        registerContainer(tier, Rect(0f, 0f, 200f, 260f))
        registerContainer(TierSlot.Unranked, Rect(0f, 270f, 200f, 400f))
        registerItem(TierSlot.Unranked, 0, Rect(0f, 270f, 80f, 390f))
    }

    private fun fill() {
        drag.registerItem(tier, 0, Rect(0f, 0f, 80f, 120f))
        drag.registerItem(tier, 1, Rect(90f, 0f, 170f, 120f))
        drag.registerItem(tier, 2, Rect(0f, 140f, 80f, 260f))
    }

    private fun fromTray(x: Float, y: Float): TierDropResult? {
        drag.start(key, TierSlot.Unranked, Offset(15f, 300f))
        drag.moveTo(Offset(x, y))
        return drag.drop()
    }

    @Test fun dropOnEmptyTierGivesIndexZero() {
        assertEquals(TierDropResult(key, tier, 0), fromTray(90f, 40f))
        assertNull(drag.drop())
    }

    @Test fun dropRightHalfInsertsAfter() {
        fill()
        assertEquals(1, fromTray(60f, 50f)?.index)
        assertEquals(2, fromTray(150f, 50f)?.index)
    }

    @Test fun dropOnSecondLineOfWrappedGrid() {
        fill()
        assertEquals(3, fromTray(60f, 190f)?.index)
        assertEquals(2, fromTray(10f, 130f)?.index)
        assertEquals(0, fromTray(10f, 129f)?.index)
    }

    @Test fun dropOutsideAnyContainerReturnsNull() {
        fill()
        assertNull(fromTray(10f, 265f))
        drag.start(key, tier, Offset(15f, 50f))
        drag.cancel()
        assertNull(drag.drop())
    }

    @Test fun noOpDropIsIgnored() {
        fill()
        drag.start(key, tier, Offset(15f, 50f))
        drag.moveTo(Offset(60f, 50f))
        assertNull(drag.drop())
        drag.start(key, tier, Offset(15f, 50f))
        // El desplazamiento automático puede cambiar el destino con el dedo inmóvil.
        drag.unregisterContainer(tier)
        drag.registerContainer(TierSlot.Tier(2), Rect(0f, 0f, 200f, 200f))
        assertNull(drag.drop())
        assertNull(fromTray(120f, 300f))
    }

    @Test fun sameRowAfterOwnPositionCompensates() {
        fill()
        drag.start(key, tier, Offset(15f, 50f))
        drag.moveTo(Offset(150f, 50f))
        assertEquals(1, drag.drop()?.index)
        drag.start(key, tier, Offset(15f, 200f))
        drag.moveTo(Offset(10f, 50f))
        assertEquals(0, drag.drop()?.index)
    }

    @Test fun keepsOriginalIndexWhileScrolling() {
        fill()
        drag.start(key, tier, Offset(15f, 50f))
        drag.moveTo(Offset(50f, 100f))
        drag.registerItem(tier, 0, Rect(0f, -100f, 80f, 20f))
        drag.registerItem(tier, 1, Rect(90f, -100f, 170f, 20f))
        drag.registerItem(tier, 2, Rect(0f, 40f, 80f, 160f))
        assertEquals(2, drag.drop()?.index)
    }
}
