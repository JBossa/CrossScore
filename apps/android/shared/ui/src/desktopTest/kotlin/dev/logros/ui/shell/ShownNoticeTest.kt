package dev.logros.ui.shell

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import dev.logros.ui.sync.SyncNotice
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalTestApi::class)
class ShownNoticeTest {
    private val ok = "Sincronizado: 1 juego"

    @Test fun successNoticeExpiresTenSecondsAfterLastChange() = runComposeUiTest {
        mainClock.autoAdvance = false
        var notice by mutableStateOf<SyncNotice?>(SyncNotice("Sincronizando…"))
        var syncing by mutableStateOf(true)
        var shown: String? = null
        setContent { shown = rememberShownNotice(notice, syncing) }
        mainClock.advanceTimeByFrame()
        // Mientras sincroniza no caduca, aunque el texto no cambie.
        mainClock.advanceTimeBy(30_000)
        assertEquals("Sincronizando…", shown)
        notice = SyncNotice(ok)
        syncing = false
        mainClock.advanceTimeByFrame()
        assertEquals(ok, shown)
        mainClock.advanceTimeBy(9_000)
        assertEquals(ok, shown)
        mainClock.advanceTimeBy(1_500)
        assertNull(shown)
        // La siguiente sincronización vuelve a mostrarse, aunque acabe con el mismo texto.
        notice = SyncNotice("Sincronizando…")
        syncing = true
        mainClock.advanceTimeByFrame()
        assertEquals("Sincronizando…", shown)
        notice = SyncNotice(ok)
        syncing = false
        mainClock.advanceTimeByFrame()
        assertEquals(ok, shown)
    }

    @Test fun errorNoticeStays() = runComposeUiTest {
        mainClock.autoAdvance = false
        var shown: String? = null
        setContent { shown = rememberShownNotice(SyncNotice("Sesión caducada", isError = true), syncing = false) }
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeBy(60_000)
        assertEquals("Sesión caducada", shown)
    }
}
