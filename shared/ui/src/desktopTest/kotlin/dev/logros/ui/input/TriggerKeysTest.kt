package dev.logros.ui.input

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TriggerKeysTest {
    @Test fun crossingPressThresholdFiresDownOnce() {
        val t = TriggerKeys()
        assertNull(t.onAxis(1, Trigger.L2, 0.2f))
        assertEquals(TriggerEdge.DOWN, t.onAxis(1, Trigger.L2, 0.7f))
        assertNull(t.onAxis(1, Trigger.L2, 0.9f))
    }

    @Test fun hysteresisIgnoresJitter() {
        val t = TriggerKeys()
        assertEquals(TriggerEdge.DOWN, t.onAxis(1, Trigger.L2, 0.8f))
        assertNull(t.onAxis(1, Trigger.L2, 0.55f))
        assertNull(t.onAxis(1, Trigger.L2, 0.65f))
        assertNull(t.onAxis(1, Trigger.L2, 0.4f))
        assertEquals(TriggerEdge.UP, t.onAxis(1, Trigger.L2, 0.2f))
    }

    @Test fun realKeyDisablesAxisForThatDevice() {
        val t = TriggerKeys()
        t.onKey(1, Trigger.L2)
        assertNull(t.onAxis(1, Trigger.L2, 0.9f))
        assertEquals(TriggerEdge.DOWN, t.onAxis(2, Trigger.L2, 0.9f))
    }

    @Test fun triggersAreIndependent() {
        val t = TriggerKeys()
        assertEquals(TriggerEdge.DOWN, t.onAxis(1, Trigger.L2, 0.9f))
        assertEquals(TriggerEdge.DOWN, t.onAxis(1, Trigger.R2, 0.9f))
        assertEquals(TriggerEdge.UP, t.onAxis(1, Trigger.L2, 0.1f))
        assertNull(t.onAxis(1, Trigger.R2, 0.5f))
    }

    @Test fun realKeyAfterAxisPressIsReportedAsDuplicate() {
        val t = TriggerKeys()
        assertEquals(TriggerEdge.DOWN, t.onAxis(1, Trigger.L2, 0.9f))
        assertTrue(t.onKey(1, Trigger.L2))
        assertNull(t.onAxis(1, Trigger.L2, 0.9f))
        assertFalse(t.onKey(1, Trigger.L2))
    }

    @Test fun resetClearsPressedState() {
        val t = TriggerKeys()
        assertEquals(TriggerEdge.DOWN, t.onAxis(1, Trigger.L2, 0.9f))
        t.reset()
        assertEquals(TriggerEdge.DOWN, t.onAxis(1, Trigger.L2, 0.9f))
    }
}
