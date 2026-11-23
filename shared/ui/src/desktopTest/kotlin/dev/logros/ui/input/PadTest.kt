package dev.logros.ui.input

import androidx.compose.ui.input.key.Key
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PadTest {
    @Test fun gamepadAndKeyboardKeys() {
        assertEquals(PadAction.BACK, padActionOf(Key.ButtonB))
        assertEquals(PadAction.BACK, padActionOf(Key.Escape))
        assertEquals(PadAction.PREV_TAB, padActionOf(Key.ButtonL1))
        assertEquals(PadAction.PREV_TAB, padActionOf(Key.PageUp))
        assertEquals(PadAction.NEXT_TAB, padActionOf(Key.ButtonR1))
        assertEquals(PadAction.NEXT_TAB, padActionOf(Key.PageDown))
        assertEquals(PadAction.SORT, padActionOf(Key.ButtonX))
        assertEquals(PadAction.SORT, padActionOf(Key.F2))
        assertEquals(PadAction.SYNC, padActionOf(Key.ButtonY))
        assertEquals(PadAction.SYNC, padActionOf(Key.F5))
    }

    @Test fun lettersNeverMap() {
        assertNull(padActionOf(Key.S))
        assertNull(padActionOf(Key.Y))
        assertNull(padActionOf(Key.One))
    }

    @Test fun hintKeysPerPlatform() {
        assertEquals(listOf("L1", "R1"), hintKeys(HintAction.TABS, true))
        assertEquals(listOf("RePág", "AvPág"), hintKeys(HintAction.TABS, false))
        assertEquals(listOf("F5"), hintKeys(HintAction.SYNC, false))
        assertEquals(listOf("A"), hintKeys(HintAction.CONFIRM, true))
        assertEquals(listOf("Enter"), hintKeys(HintAction.CONFIRM, false))
        assertEquals(listOf("B"), hintKeys(HintAction.BACK, true))
        assertEquals(listOf("Esc"), hintKeys(HintAction.BACK, false))
        assertEquals(listOf("X"), hintKeys(HintAction.SORT, true))
        assertEquals(listOf("F2"), hintKeys(HintAction.SORT, false))
    }
}
