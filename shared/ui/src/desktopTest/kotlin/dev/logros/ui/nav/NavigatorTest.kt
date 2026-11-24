package dev.logros.ui.nav

import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.ui.shell.RailItem
import dev.logros.ui.shell.neighbourProfile
import dev.logros.ui.shell.railItems
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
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

    @Test fun railItemsOrder() {
        val items = railItems(listOf(Platform.XBOX, Platform.RETROACHIEVEMENTS, Platform.PSN))
        assertEquals(
            listOf(
                RailItem.Home, RailItem.Games, RailItem.Accounts,
                RailItem.Profile(Platform.PSN), RailItem.Profile(Platform.RETROACHIEVEMENTS), RailItem.Profile(Platform.XBOX),
            ),
            items,
        )
        assertEquals(listOf(RailItem.Home, RailItem.Games, RailItem.Accounts), railItems(emptyList()))
    }

    @Test fun neighbourProfileClamps() {
        val linked = listOf(Platform.XBOX, Platform.STEAM, Platform.PSN)
        assertEquals(Platform.STEAM, neighbourProfile(Platform.PSN, linked, 1))
        assertEquals(Platform.XBOX, neighbourProfile(Platform.STEAM, linked, 1))
        assertNull(neighbourProfile(Platform.XBOX, linked, 1))
        assertNull(neighbourProfile(Platform.PSN, linked, -1))
        assertEquals(Platform.PSN, neighbourProfile(Platform.STEAM, linked, -1))
        assertNull(neighbourProfile(Platform.RETROACHIEVEMENTS, linked, 1))
    }

    @Test fun homeAndProfileAreDestinations() {
        val n = Navigator(Dest.Home)
        n.push(Dest.Profile(Platform.STEAM))
        assertEquals(Dest.Profile(Platform.STEAM), n.current.value)
    }

    @Test fun replaceTopDoesNotStack() {
        val n = Navigator(Dest.Home)
        n.push(Dest.Profile(Platform.PSN))
        n.replaceTop(Dest.Profile(Platform.STEAM))
        assertEquals(Dest.Profile(Platform.STEAM), n.current.value)
        n.back()
        assertEquals(Dest.Home, n.current.value)
        n.replaceTop(Dest.Profile(Platform.XBOX))
        assertEquals(false, n.canGoBack)
    }
}
