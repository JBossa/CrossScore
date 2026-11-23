package dev.logros.ui.nav

import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NavigatorTest {
    private val key = GameKey(Platform.STEAM, "620")

    @Test fun backAtRootReturnsFalse() {
        val n = Navigator()
        assertFalse(n.back())
        assertEquals(Dest.Games, n.current.value)
    }

    @Test fun pushAndBack() {
        val n = Navigator()
        n.push(Dest.GameDetail(key))
        assertEquals(Dest.GameDetail(key), n.current.value)
        assertTrue(n.canGoBack)
        assertTrue(n.back())
        assertEquals(Dest.Games, n.current.value)
    }

    @Test fun switchToResetsStack() {
        val n = Navigator()
        n.push(Dest.GameDetail(key))
        n.switchTo(Dest.Accounts)
        assertEquals(Dest.Accounts, n.current.value)
        assertFalse(n.canGoBack)
    }
}
